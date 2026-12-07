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
 * The key is derived from tags only: title, artist, album and duration
 * (rounded to the second). Case, spacing and Unicode form are ignored, so
 * "Café " and "cafe\u0301" match. Known limitation: untagged files that
 * share a duration collide, because their tags are all placeholders.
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
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    internal fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .trim()
            .replace(whitespace, " ")
}

val LocalSong.stableKey: String
    get() = SongKey.of(title, artist, album, durationMs)
