package com.rex.rexy

import android.content.Context
import android.graphics.*
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.benchmark.writeArtworkFixtures
import com.rex.rexy.data.local.*
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.feature.library.*
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

internal class CaptureFixtures(app: Context) {
    private val albums = listOf("After Rain", "Tidal Drift", "Glass Cities", "Daybreak", "Red Earth", "High Water", "Satellite", "Winter Light")
    private val artists = listOf("Mira Vale", "North Pier", "June Atlas", "Sora Lane", "Kiran Blue", "Night Ferry", "Ada Finch", "The Low Hills")
    private val titles = listOf("Night Train", "Open Water", "Neon Signs", "Sunrise", "Clay", "Night Ferry", "In Orbit", "Snowfall",
        "Night Windows", "Low Tide", "Paper Skies", "First Light", "Long Roads", "Lanterns", "Small Hours", "Still Air",
        "Platform Nine", "Kites", "Under Glass", "Wake Up", "Saffron", "Half Moon", "Gravity", "North Wind")
    private val lines = listOf("Tickets folded in my sleeve", "The last train takes its time", "I trace a river on the glass",
        "Your street slips out of sight", "Every window holds a star", "The rails hum softly now", "We cross the sleeping valley",
        "A silver thread of sound", "Morning finds the rooftops", "The hills are turning blue", "I watch the city waking", "And save a seat for you")
    private val lyrics = lines.mapIndexed { i, line -> "[00:${(i * 5).toString().padStart(2, '0')}.00]$line" }.joinToString("\n")
    val songs: List<LocalSong>
    val session = LibrarySession()
    val playlist: String

    init {
        check(app.packageName == "com.rex.rexy.instrumented")
        RexySettings.setAutoFetchLyrics(app, false)
        RexySettings.setDownloadArtistProfiles(app, false)
        val covers = albums.indices.map(::cover)
        val files = writeArtworkFixtures(app.filesDir.resolve("tracks").apply { mkdirs() }, titles.size, lyrics, extendFirstTrack = true) { covers[it % covers.size] }
        songs = files.mapIndexed { i, file ->
            val a = i % albums.size
            file.copy(id = 10001L + i, title = titles[i], album = albums[a], artist = artists[a],
                albumId = a + 1L, durationMs = 213000L + i * 1300, dateAddedSeconds = 1784000000L - i * 86400)
        }
        MusicCollections.updateLibrary(app, songs)
        songs.take(10).forEach { FavoritesStore.toggle(app, it) }
        songs.take(14).reversed().forEach { ListeningHistoryStore.record(app, it) }
        val db = RexyDatabase.create(app)
        val now = System.currentTimeMillis()
        songs.take(8).forEachIndexed { i, song ->
            val time = now - (i + 1) * 86400000L
            db.lyrics().put(LyricsEntry(song.stableKey, "fetched", song.title, song.artist, song.album,
                song.durationMs, org.json.JSONObject().put("syncedLyrics", lyrics).toString(), true, null))
            db.memories().insert(SongMemory("note$i", song.stableKey, song.title, song.artist, song.album,
                song.durationMs, "Train ride through the hills", time, time, 25000, lines[5]))
            db.playEvents().insertSessions(listOf(PlayEvent(songKey = song.stableKey, title = song.title,
                artist = song.artist, album = song.album, durationMs = song.durationMs, startedAtMs = time,
                listenedMs = song.durationMs, completed = true, sessionId = "ride$i")))
        }
        playlist = runBlocking {
            val ids = listOf("On the Road", "Quiet Mornings", "Late Night", "Sunday Walks").mapIndexed { i, name ->
                PlaylistStore.create(app, name).also { PlaylistStore.add(app, it, songs.drop(i * 3).take(9)) }
            }
            session.playlists = PlaylistStore.observe(app).first()
            ids.first()
        }
        session.groups = buildLibraryGroups(songs)
    }

    private fun cover(i: Int): ByteArray {
        val asset = when (albums[i]) {
            "After Rain" -> "after-rain.png"
            "Tidal Drift" -> "tidal-drift.png"
            "Glass Cities" -> "glass-cities.png"
            else -> null
        }
        val png = if (asset == null) proceduralCover(i) else {
            val assets = InstrumentationRegistry.getInstrumentation().context.assets
            assets.open("showcase/artwork/$asset").use { it.readBytes() }
        }
        return byteArrayOf(0) + "image/png".toByteArray() + byteArrayOf(0, 3, 0) + png
    }

    private fun proceduralCover(i: Int): ByteArray {
        val image = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        fun tone(offset: Int, saturation: Float, brightness: Float) =
            Color.HSVToColor(floatArrayOf((218f + i * 137 + offset) % 360, saturation, brightness))
        paint.shader = LinearGradient(0f, 0f, 190f, 560f, tone(0, .8f, .48f), tone(65, .42f, 1f), Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        paint.shader = null
        paint.color = tone(150, .26f, 1f)
        canvas.drawCircle(150f + i * 145 % 340, 210f + i * 43 % 120, 100f + i * 12, paint)
        repeat(5) { layer ->
            paint.color = tone(50 - layer * 10, .65f, .61f - .11f * layer)
            val path = Path().apply {
                moveTo(0f, 640f)
                for (x in 0..640 step 4) lineTo(x.toFloat(), 350f + layer * 60 + 66f * kotlin.math.sin(x / 113f + layer + i))
                lineTo(640f, 640f)
                close()
            }
            canvas.drawPath(path, paint)
        }
        return ByteArrayOutputStream().apply {
            image.compress(Bitmap.CompressFormat.PNG, 100, this)
            image.recycle()
        }.toByteArray()
    }
}
