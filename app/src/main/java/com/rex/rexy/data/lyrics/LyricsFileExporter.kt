package com.rex.rexy.data.lyrics

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.rex.rexy.data.local.LocalSong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object LyricsFileExporter {
    data class Document(val name: String, val text: String)

    suspend fun prepare(context: Context, song: LocalSong, lines: List<LyricLine>, offsetMs: Int): Document =
        withContext(Dispatchers.IO) {
            require(lines.any { it.text.isNotBlank() }) { "No synchronized lyrics to export." }
            val displayName = try {
                context.contentResolver.query(song.uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            } catch (_: Exception) { null }
            val base = displayName?.substringBeforeLast('.') ?: song.title
            val name = base.map { if (it.isISOControl() || it in "\\/:*?\"<>|") '_' else it }
                .joinToString("").trim().trim('.').take(180).ifBlank { "Lyrics" }
            Document("$name.lrc", encodeLrc(lines, offsetMs))
        }

    suspend fun write(context: Context, uri: Uri, document: Document) = withContext(Dispatchers.IO) {
        val expected = document.text.toByteArray(Charsets.UTF_8)
        val resolver = context.contentResolver
        val output = resolver.openOutputStream(uri, "wt") ?: error("Could not open the selected file.")
        output.use { it.write(expected); it.flush() }
        val input = resolver.openInputStream(uri) ?: error("Could not verify exported lyrics.")
        input.use { stream ->
            val actual = ByteArray(expected.size)
            var position = 0
            while (position < actual.size) {
                val n = stream.read(actual, position, actual.size - position)
                if (n <= 0) break
                position += n
            }
            check(position == expected.size && expected.contentEquals(actual) && stream.read() == -1) {
                "Lyrics export verification failed."
            }
        }
    }
}
