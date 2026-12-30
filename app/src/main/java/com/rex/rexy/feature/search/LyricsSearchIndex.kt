package com.rex.rexy.feature.search

import android.content.Context
import android.icu.lang.UCharacter
import android.icu.text.Normalizer2
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LyricsResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.regex.Pattern

private val canonicalText = Normalizer2.getNFCInstance()
private val extraWhitespace = Pattern.compile("""[\p{Z}\s\x1c-\x1f]{2,}|[\p{Z}\s\x1c-\x1f&&[^ ]]""")
private val lyricWord = Pattern.compile("""[\p{L}\p{N}][\p{L}\p{M}\p{N}]*(?:['’][\p{L}\p{N}][\p{L}\p{M}\p{N}]*)*""")
private const val MIN_LYRIC_WORDS = 3
private const val MIN_LYRIC_CHARACTERS = 10
private const val EXCERPT_LENGTH = 112
private const val LEADING_CONTEXT = 24

internal data class LyricMatch(
    val song: LocalSong,
    val excerpt: String,
    val highlightStart: Int,
    val highlightEnd: Int
)

@JvmInline
internal value class LyricsPhrase private constructor(val words: String) {
    companion object {
        fun from(term: String, checkActive: () -> Unit = {}): LyricsPhrase? {
            val matcher = lyricWord.matcher(term)
            val distinctWords = HashSet<String>()
            val phrase = StringBuilder()
            var characters = 0
            while (matcher.find()) {
                checkActive()
                val word = normalizeWord(matcher.group())
                if (distinctWords.size < MIN_LYRIC_WORDS) distinctWords.add(word)
                characters += word.codePointCount(0, word.length)
                if (phrase.isNotEmpty()) phrase.append(' ')
                phrase.append(word)
            }
            if (distinctWords.size < MIN_LYRIC_WORDS || characters < MIN_LYRIC_CHARACTERS) return null
            return LyricsPhrase(phrase.toString())
        }
    }
}

internal class LyricsSearchIndex private constructor(private val tracks: List<IndexedLyrics>) {
    private val longestTrack = tracks.maxOfOrNull { it.searchable.length } ?: 0
    val isEmpty get() = tracks.isEmpty()

    fun match(term: String, checkActive: () -> Unit): List<LyricMatch> =
        LyricsPhrase.from(term, checkActive)?.let { match(it, checkActive) }.orEmpty()

    fun match(phrase: LyricsPhrase, checkActive: () -> Unit): List<LyricMatch> {
        if (phrase.words.length > longestTrack - 2) return emptyList()
        // Both sides are padded so only adjacent whole words can match.
        val needle = " ${phrase.words} "
        return buildList {
            for (track in tracks) {
                checkActive()
                val start = track.searchable.indexOf(needle)
                if (start >= 0) {
                    add(track.excerpt(start, start + phrase.words.length, checkActive))
                }
            }
        }
    }

    companion object {
        suspend fun build(context: Context, library: List<LocalSong>): LyricsSearchIndex = withContext(Dispatchers.Default) {
            val tracks = ArrayList<IndexedLyrics>()
            LyricsRepository.readStoredLyrics(context, library) { song, lyrics ->
                val text = when (lyrics) {
                    is LyricsResult.Plain -> LyricsRepository.withoutTimestamps(lyrics.text)
                    is LyricsResult.Synced -> lyrics.lines.joinToString(" ") { it.text }
                    else -> return@readStoredLyrics
                }
                val display = collapseWhitespace(text)
                // After whitespace collapse these lines already have the required word boundaries.
                if (display.isNotEmpty() && display.all {
                        it == ' ' || it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9'
                    }) {
                    tracks.add(IndexedLyrics(song, display, " ${display.lowercase()} ", directOffsets = true))
                    return@readStoredLyrics
                }
                val ascii = display.all { it.code < 128 }
                val words = if (ascii) display.lowercase() else display
                val searchable = buildString(display.length + 2) {
                    append(' ')
                    val matcher = lyricWord.matcher(words)
                    while (matcher.find()) {
                        ensureActive()
                        if (ascii) {
                            for (offset in matcher.start() until matcher.end()) {
                                val char = words[offset]
                                if (char != '\'') append(char)
                            }
                        } else {
                            append(normalizeWord(matcher.group()))
                        }
                        append(' ')
                    }
                }
                if (searchable.length > 1) {
                    // ASCII word normalization only removes or replaces characters. Equal
                    // lengths after removing the two boundary spaces preserve the offsets.
                    val directOffsets = ascii && searchable.length == display.length + 2
                    tracks.add(IndexedLyrics(song, display, searchable, directOffsets))
                }
            }
            tracks.sortWith { a, b ->
                ensureActive()
                a.song.displayTitle.compareTo(b.song.displayTitle, ignoreCase = true)
            }
            LyricsSearchIndex(tracks)
        }
    }
}

private class IndexedLyrics(
    val song: LocalSong,
    val display: String,
    val searchable: String,
    private val directOffsets: Boolean
) {
    fun excerpt(start: Int, end: Int, checkActive: () -> Unit): LyricMatch {
        var matchStart = start
        var matchEnd = end
        if (!directOffsets) {
            // Recover original spelling and punctuation without an offset table for every song.
            val matcher = lyricWord.matcher(display)
            var normalizedOffset = 0
            while (matcher.find()) {
                checkActive()
                val wordEnd = normalizedOffset + normalizeWord(matcher.group()).length
                if (normalizedOffset == start) matchStart = matcher.start()
                if (wordEnd >= end) {
                    matchEnd = matcher.end()
                    break
                }
                normalizedOffset = wordEnd + 1
            }
        }

        var excerptStart = (matchStart - LEADING_CONTEXT).coerceAtLeast(0)
        if (excerptStart > 0 && display[excerptStart - 1] != ' ') {
            val nextSpace = display.indexOf(' ', excerptStart)
            excerptStart = if (nextSpace in excerptStart until matchStart) nextSpace + 1 else matchStart
        }
        if (matchEnd <= matchStart + EXCERPT_LENGTH && matchEnd - excerptStart > EXCERPT_LENGTH) {
            excerptStart = matchStart
        }
        var excerptEnd = (excerptStart + EXCERPT_LENGTH).coerceAtMost(display.length)
        if (excerptEnd < display.length && display[excerptEnd] != ' ') {
            val previousSpace = display.lastIndexOf(' ', excerptEnd - 1)
            if (previousSpace >= matchEnd) excerptEnd = previousSpace
        }
        if (excerptEnd < display.length && display[excerptEnd].isLowSurrogate()) excerptEnd++
        val prefix = if (excerptStart > 0) "…" else ""
        val suffix = if (excerptEnd < display.length) "…" else ""
        return LyricMatch(
            song, prefix + display.substring(excerptStart, excerptEnd) + suffix,
            matchStart - excerptStart + prefix.length,
            minOf(matchEnd, excerptEnd) - excerptStart + prefix.length
        )
    }
}

private fun normalizeWord(word: String): String {
    for (char in word) {
        if (char.code >= 128) {
            val unpunctuated = word.replace("'", "").replace("’", "")
            return UCharacter.foldCase(canonicalText.normalize(unpunctuated), true)
        }
    }
    return word.replace("'", "").lowercase()
}

private fun collapseWhitespace(text: String): String = extraWhitespace.matcher(text).replaceAll(" ").trim()
