package com.rex.rexy.data.lyrics

import java.util.Locale

/** Editor state independent of Compose and the database. Null = not yet marked. */
internal data class LyricsSyncDraft(val text: List<String>, val times: List<Long?>) {
    init {
        require(text.isNotEmpty() && text.size == times.size && text.size <= 2000)
        require(text.sumOf { it.length } <= 128_000)
        require(text.all { it.isNotBlank() && '\n' !in it && '\r' !in it && !timestamp.containsMatchIn(it) && !offset.containsMatchIn(it) }) {
            "Lyrics contain unsupported timestamp tags."
        }
        require(times.filterNotNull().zipWithNext().all { (a, b) -> a < b })
        require(times.filterNotNull().all { it in 0..MAX_TIMESTAMP })
    }
    val complete get() = times.all { it != null }
    val count get() = times.count { it != null }

    /** LRC is written to millisecond precision; keep neighboring lines distinct. */
    fun mark(index: Int, time: Long, duration: Long): LyricsSyncDraft {
        require(index in text.indices && duration > 0) { "No active song." }
        val previous = times.take(index).lastOrNull { it != null }
        val next = times.drop(index + 1).firstOrNull { it != null }
        require(time in 0..minOf(duration, MAX_TIMESTAMP) &&
            (previous == null || time > previous) && (next == null || time < next)) {
            "Timestamp must be between the neighboring marked lines."
        }
        return copy(times = times.toMutableList().apply { this[index] = time })
    }

    fun clear(index: Int): LyricsSyncDraft = copy(times = times.toMutableList().apply { this[index] = null })
    fun lines(): List<LyricLine> {
        require(complete) { "Mark every lyric line first." }
        return text.mapIndexed { i, line -> LyricLine(requireNotNull(times[i]), line) }
    }

    companion object {
        private const val MAX_TIMESTAMP = 86_400_000L
        private val timestamp = Regex("""\[\d+:\d{1,2}(?:[.:]\d{1,3})?]""")
        private val offset = Regex("""\[offset:[+-]?\d+]""", RegexOption.IGNORE_CASE)
        fun from(result: LyricsResult, savedOffsetMs: Int): LyricsSyncDraft = when (result) {
            is LyricsResult.Plain -> result.text.lines().map { it.trim() }.filter { it.isNotBlank() }.let {
                LyricsSyncDraft(it, List(it.size) { null })
            }
            is LyricsResult.Synced -> {
                val lines = result.lines.filter { it.text.isNotBlank() }
                // Imported lyrics sometimes have tied timestamps. Start untimed in
                // that case rather than silently change their relative timing.
                val times = lines.map { (it.timeMs + savedOffsetMs).coerceAtLeast(0L) }
                LyricsSyncDraft(lines.map { it.text }, if (times.zipWithNext().all { (a,b) -> a < b } && times.all { it <= MAX_TIMESTAMP }) times else List(lines.size) { null })
            }
            else -> error("Get lyrics before synchronizing them.")
        }
    }
}

internal fun lrcTimestamp(ms: Long): String {
    val value = ms.coerceAtLeast(0L)
    return String.format(Locale.ROOT, "%02d:%02d.%03d", value / 60000L, value / 1000L % 60L, value % 1000L)
}

internal fun encodeLrc(lines: List<LyricLine>, offsetMs: Int = 0): String = buildString {
    // Bake the current Rexy delay into the timestamps; no ambiguous offset tag.
    lines.forEach { line ->
        val time = (line.timeMs + offsetMs).coerceAtLeast(0L)
        append('[').append(lrcTimestamp(time)).append(']')
        append(line.text.replace('\n', ' ').replace('\r', ' ')).append('\n')
    }
}
