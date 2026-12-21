package com.rex.rexy.benchmark

import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.PlayEvent
import com.rex.rexy.data.local.PlaylistStore
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.lyrics.LyricsRepository
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Collections
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

internal class IntegratedMediaFixture(private val app: Context) : AutoCloseable {
    private val resolver = app.contentResolver
    private val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val folder = "Music/RexyPhase74-${UUID.randomUUID()}/"
    private val uris = Collections.synchronizedList(mutableListOf<Uri>())

    init {
        check(app.packageName == "com.rex.rexy.instrumented" && Process.myUid() >= 100_000)
        check(LocalSongReader.readRaw(app).isEmpty()) { "Use a fresh secondary benchmark user with an empty library." }
    }

    suspend fun populate(count: Int) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val audio = instrumentation.context.assets.open("artwork/without-cover.mp3").use { it.readBytes() }
        val tagEnd = 10 + (6..9).fold(0) { acc, i -> (acc shl 7) or (audio[i].toInt() and 127) }
        // Skip the LAME Info frame, which advertises the original 400 ms duration.
        val offset = tagEnd + 182
        check(audio[offset] == 0xff.toByte() && audio[offset + 1] == 0xf3.toByte())
        val pictures = List(24) { baselineEmbeddedPicture(it, noise = false) }
        val start = android.os.SystemClock.elapsedRealtimeNanos()
        for (startIndex in 0 until count step 200) {
            val last = (startIndex + 200).coerceAtMost(count)
            coroutineScope {
                for (worker in 0 until 4) {
                    launch(Dispatchers.IO) {
                        for (i in startIndex + worker until last step 4) {
                            publish(i, count, audio, offset, pictures)
                        }
                    }
                }
            }
            if (last % 1000 == 0) Log.i(BASELINE_TAG, "integrated_fixture_progress tracks=$last")
        }

        val songs = LocalSongReader.read(app)
        check(songs.size == count && songs.first().title == title(0) && songs.first().durationMs > 180_000) {
            "Expected $count tagged tracks and an extended playback track, got ${songs.size}, " +
                "${songs.firstOrNull()?.title}, ${songs.firstOrNull()?.durationMs}"
        }
        val db = RexyDatabase.create(app)
        val now = System.currentTimeMillis()
        db.runInTransaction(Runnable {
            repeat(4) { round ->
                val events = songs.mapIndexed { index, song ->
                    PlayEvent(
                        songKey = song.stableKey, title = song.title, artist = song.artist, album = song.album,
                        durationMs = song.durationMs, startedAtMs = now - (index % 120 + round * 31 + 1) * 86_400_000L,
                        listenedMs = song.durationMs, completed = true, sessionId = "phase74-$round-$index"
                    )
                }
                db.playEvents().insertSessions(events)
            }
        })
        repeat(12) { index ->
            val id = PlaylistStore.create(app, "Archive Playlist ${index + 1}")
            PlaylistStore.add(app, id, songs.filterIndexed { i, _ -> (i + index) % 13 == 0 })
        }
        LyricsRepository.importText(app, songs.first(), (0 until 78).joinToString("\n") { line ->
            val seconds = line * 4
            "[%02d:%02d.00]Archive lyric line %02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60, line)
        })
        Log.i(BASELINE_TAG, "integrated_fixture count=$count setupMs=${elapsedMs(start)}")
    }

    private fun publish(i: Int, count: Int, audio: ByteArray, offset: Int, pictures: List<ByteArray>) {
        val album = i / 10
        val title = title(i)
        val artist = "Archive Artist ${album % (count / 20)}"
        val release = "Archive Album ${album.toString().padStart(4, '0')}"
        val picture = if (album % 4 == 3) null else pictures[(album * 7) % pictures.size]
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$title.mp3")
            put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
        }
        val uri = checkNotNull(resolver.insert(collection, values))
        uris += uri
        val payload = ByteArrayOutputStream()
        DataOutputStream(payload).apply {
            frame("TIT2", byteArrayOf(0) + title.toByteArray())
            frame("TPE1", byteArrayOf(0) + artist.toByteArray())
            frame("TALB", byteArrayOf(0) + release.toByteArray())
            if (picture != null) frame("APIC", picture)
        }
        DataOutputStream(checkNotNull(resolver.openOutputStream(uri)).buffered()).use { output ->
            output.writeBytes("ID3")
            output.write(byteArrayOf(3, 0, 0))
            for (shift in 21 downTo 0 step 7) output.writeByte((payload.size() shr shift) and 127)
            payload.writeTo(output)
            repeat(if (i < 3) 900 else 8 + i % 16) { output.write(audio, offset, audio.size - offset) }
        }
        check(resolver.update(uri, ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
        }, null, null) == 1)
    }

    override fun close() {
        for (batch in uris.chunked(100)) {
            val operations = batch.mapTo(ArrayList()) { ContentProviderOperation.newDelete(it).build() }
            resolver.applyBatch(MediaStore.AUTHORITY, operations)
        }
    }

    private fun DataOutputStream.frame(id: String, data: ByteArray) {
        writeBytes(id)
        writeInt(data.size)
        writeShort(0)
        write(data)
    }

    companion object {
        fun title(index: Int): String = "Archive Track " + index.toString().padStart(5, '0')
    }
}
