package com.rex.rexy.data.local

import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/**
 * A song identity that survives reinstalls, backups and library rescans.
 *
 * MediaStore ids and content URIs are device-specific and can change, so
 * anything that must outlive them (listening history, and later favorites,
 * lyrics and playlists) should be keyed by this instead.
 *
 * The original key is derived from title, artist, album and duration
 * (rounded to the second). Case, spacing and Unicode form are ignored, so
 * "Café " and "cafe\u0301" match. Known limitation: untagged files that
 * share a duration collide because their tags are all placeholders. Rexy keeps
 * the original identity when a confirmed file edit changes those tags.
 */
object SongKey {

    private val whitespace = Regex("\\s+")

    fun of(
        title: String,
        artist: String,
        album: String,
        durationMs: Long
    ): String {
        val canonical = listOf(
            normalize(title),
            normalize(artist),
            normalize(album),
            ((durationMs + 500L) / 1_000L).toString()
        ).joinToString("\u001F")

        val digest = MessageDigest
            .getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))

        // 96 bits is plenty for a personal library and keeps rows small.
        return digest.lowerHex(12)
    }

    internal fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .trim()
            .replace(whitespace, " ")
}

val LocalSong.stableKey: String
    get() = identityKey

internal fun ByteArray.lowerHex(count: Int = size): String = buildString(count * 2) {
    val digits = "0123456789abcdef"
    repeat(count) { index ->
        val byte = this@lowerHex[index].toInt()
        append(digits[(byte ushr 4) and 15])
        append(digits[byte and 15])
    }
}
