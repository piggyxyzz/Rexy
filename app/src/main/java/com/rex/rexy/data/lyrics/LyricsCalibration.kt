package com.rex.rexy.data.lyrics

import com.rex.rexy.data.local.lowerHex
import java.security.MessageDigest
import kotlin.math.roundToLong

internal const val MAX_LYRIC_TIME_MS = 86_400_000L

data class LyricsCalibration(
    val fingerprint: String,
    val firstLineMs: Long,
    val firstVoiceMs: Long,
    val lastLineMs: Long,
    val lastVoiceMs: Long,
    val offsetAtMarkMs: Int
) {
    init {
        require(fingerprint.length == 64 && fingerprint.all { it in '0'..'9' || it in 'a'..'f' })
        require(firstLineMs in 0 until lastLineMs && lastLineMs <= MAX_LYRIC_TIME_MS) {
            "Choose a later line for the second mark."
        }
        require(firstVoiceMs in 0 until lastVoiceMs && lastVoiceMs <= MAX_LYRIC_TIME_MS) {
            "Mark the second line after the first one."
        }
        require(offsetAtMarkMs in -5000..5000)
    }

    internal fun matches(source: LyricsResult.Synced, durationMs: Long): Boolean =
        lastVoiceMs < durationMs && (fingerprint == source.fingerprint || fingerprint == source.calibrationOrigin) &&
            source.lines.any { it.timeMs == firstLineMs && it.text.isNotBlank() } &&
            source.lines.any { it.timeMs == lastLineMs && it.text.isNotBlank() }
}

internal fun lyricFingerprint(lines: List<LyricLine>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (line in lines) {
        val bytes = line.text.toByteArray(Charsets.UTF_8)
        digest.update("${line.timeMs}:${bytes.size}:".toByteArray(Charsets.UTF_8))
        digest.update(bytes)
    }
    return digest.digest().lowerHex()
}

// Always start with the parsed source. Marks are actual playback times, so only
// changes to fine tuning since calibration move the two marked lines.
internal fun LyricsResult.Synced.timedLines(
    calibration: LyricsCalibration?,
    offsetMs: Int,
    durationMs: Long
): List<LyricLine> {
    val marks = calibration?.takeIf { it.matches(this, durationMs) }
    if (marks == null && offsetMs == 0) return lines
    val scale = if (marks == null) 1.0 else
        (marks.lastVoiceMs - marks.firstVoiceMs).toDouble() / (marks.lastLineMs - marks.firstLineMs)
    return lines.map { line ->
        val base = if (marks == null) line.timeMs else {
            val delta = (line.timeMs - marks.firstLineMs) * scale
            (marks.firstVoiceMs + delta - marks.offsetAtMarkMs).roundToLong()
        }
        line.copy(timeMs = (base.coerceIn(-MAX_LYRIC_TIME_MS, MAX_LYRIC_TIME_MS) + offsetMs).coerceIn(0L, durationMs))
    }
}
