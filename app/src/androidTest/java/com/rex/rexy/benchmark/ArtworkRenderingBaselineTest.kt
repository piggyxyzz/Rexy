package com.rex.rexy.benchmark

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.MotionEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.data.local.LocalArtworkReader.Diagnostic
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.artworkSampleSize
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.feature.library.LocalMusicScreen
import com.rex.rexy.feature.search.SearchScreen
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.ui.navigation.RexyTab
import com.rex.rexy.ui.navigation.RexyTabContent
import com.rex.rexy.ui.player.RexyPlayerHost
import com.rex.rexy.ui.theme.RexyTheme
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test

class ArtworkRenderingBaselineTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext

    @Test fun realArtworkPipeline() = runBlocking<Unit>(Dispatchers.IO) {
        val directory = fixtureDirectory()
        try {
            val songs = writeArtworkFixtures(directory, 24)
            LocalArtworkReader.clear(app)
            enableBaselineArtworkCounters(app)
            val sources = songs.map { LocalArtworkReader.Source(it.uri, null) }
            val samples = listOf("cold", "warm_memory", "warm_disk", "after_invalidation")
            for (stage in samples) {
                if (stage == "warm_disk") {
                    LocalArtworkReader.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
                }
                if (stage == "after_invalidation") LocalArtworkReader.invalidateSources()
                val before = LocalArtworkReader.diagnostics()
                val latencies = sources.map { source ->
                    val started = SystemClock.elapsedRealtimeNanos()
                    val bitmap = checkNotNull(LocalArtworkReader.load(app, source, 256))
                    check(maxOf(bitmap.width, bitmap.height) == 256)
                    elapsedMs(started)
                }
                Log.i(TAG, "load stage=$stage sampleMs=${latencies.joinToString(",")} ${cacheStats(before)}")
            }

            LocalArtworkReader.clear(app)
            val parallelBefore = LocalArtworkReader.diagnostics()
            val batchStart = SystemClock.elapsedRealtimeNanos()
            val pairs = sources.chunked(2).map { pair ->
                val started = SystemClock.elapsedRealtimeNanos()
                coroutineScope {
                    pair.map { source -> async { checkNotNull(LocalArtworkReader.load(app, source, 256)) } }.awaitAll()
                }
                elapsedMs(started)
            }
            Log.i(TAG, "load stage=cold_pairs sampleMs=${pairs.joinToString(",")} " +
                "batchMs=${elapsedMs(batchStart)} ${cacheStats(parallelBefore)}")

            LocalArtworkReader.clear(app)
            val before = LocalArtworkReader.diagnostics()
            coroutineScope {
                val clients = List(12) { async { LocalArtworkReader.load(app, sources.first(), 256) } }
                repeat(6) { clients[it].cancelAndJoin() }
                val images = clients.drop(6).awaitAll()
                check(images.first() != null && images.all { it === images.first() })
            }
            Log.i(TAG, "concurrency clients=12 cancelled=6 ${cacheStats(before)}")
            sampleStages(songs, directory)
            memory("pipeline_end")
        } finally {
            LocalArtworkReader.clear(app)
            directory.deleteRecursively()
        }
    }

    private fun sampleStages(songs: List<LocalSong>, directory: File) {
        val output = File(directory, "stage.webp")
        for (song in songs) {
            val extraction = SystemClock.elapsedRealtimeNanos()
            val bytes = MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(app, song.uri)
                checkNotNull(retriever.embeddedPicture)
            }
            val extractMs = elapsedMs(extraction)
            val decoding = SystemClock.elapsedRealtimeNanos()
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            val edge = maxOf(options.outWidth, options.outHeight)
            options.inJustDecodeBounds = false
            options.inSampleSize = artworkSampleSize(edge, 256)
            options.inPreferredConfig = Bitmap.Config.ARGB_8888
            val decoded = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
            val decodeMs = elapsedMs(decoding)
            val scaling = SystemClock.elapsedRealtimeNanos()
            val ratio = 256f / maxOf(decoded.width, decoded.height)
            val thumbnail = Bitmap.createScaledBitmap(decoded, (decoded.width * ratio).roundToInt(),
                (decoded.height * ratio).roundToInt(), true)
            val scaleMs = elapsedMs(scaling)
            val encoding = SystemClock.elapsedRealtimeNanos()
            output.outputStream().buffered().use {
                check(thumbnail.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 0, it))
            }
            Log.i(TAG, "stages edge=$edge encodedBytes=${bytes.size} extractMs=$extractMs decodeMs=$decodeMs scaleMs=$scaleMs writeMs=${elapsedMs(encoding)}")
            if (thumbnail !== decoded) thumbnail.recycle()
            decoded.recycle()
        }
        output.delete()
    }

    @Test fun realArtworkRendering() {
        val directory = fixtureDirectory()
        val sessions = HandlerThread("artwork-frame-metrics").apply { start() }
        val songs = writeArtworkFixtures(directory, 48)
        runBlocking { LocalArtworkReader.clear(app); enableBaselineArtworkCounters(app) }
        RexySettings.setAutoFetchLyrics(app, false)
        val tab = mutableStateOf(RexyTab.Search)
        val open = mutableIntStateOf(0)
        val playerState = mutableStateOf(PlaybackUiState())
        val position = mutableLongStateOf(0)
        var engine: ExoPlayer? = null
        try {
            compose.setContent {
                RexyTheme(darkTheme = true) {
                    Box(Modifier.fillMaxSize()) {
                        RexyTabContent(tab.value) { destination ->
                            if (destination == RexyTab.Search) {
                                SearchScreen(songs, true, false, false, {}, "Cover", {}, { _, _ -> })
                            } else {
                                LocalMusicScreen({}, { _, _ -> }, null, false, false, {}, {},
                                    songs, true, false, false, {})
                            }
                        }
                        RexyPlayerHost(
                            songs.first().takeIf { playerState.value.song != null }, songs, { _, _ -> },
                            playerState.value, position, open.intValue, {}, {}, { _, _ -> }, { null },
                            { null }, { null }, { false }, { _, _ -> false }, {}
                        )
                    }
                }
            }
            val list = compose.onNode(hasScrollToIndexAction())
            val bounds = list.fetchSemanticsNode().boundsInRoot
            measureFrames("cold_scroll", sessions) { scroll(bounds) }
            measureFrames("warm_scroll", sessions) { scroll(bounds) }
            memory("before_navigation")
            compose.mainClock.autoAdvance = false
            measureFrames("tabs", sessions) {
                repeat(6) {
                    compose.runOnIdle { tab.value = if (it % 2 == 0) RexyTab.Library else RexyTab.Search }
                    advanceTransition(24)
                }
            }
            compose.mainClock.autoAdvance = true
            memory("after_navigation")

            compose.runOnIdle {
                engine = ExoPlayer.Builder(app).build().also { player ->
                    player.setMediaItem(MediaItem.fromUri(songs.first().uri))
                    player.repeatMode = Player.REPEAT_MODE_ONE
                    player.volume = 0f
                    player.prepare()
                    player.play()
                }
            }
            compose.waitUntil(8_000) { compose.runOnIdle { engine?.isPlaying == true } }
            compose.runOnIdle {
                playerState.value = PlaybackUiState(song = songs.first(), isPlaying = true,
                    durationMs = checkNotNull(engine).duration)
            }
            compose.mainClock.autoAdvance = false
            measureFrames("player_and_lyrics", sessions) {
                repeat(3) {
                    compose.runOnIdle { open.intValue++ }
                    advanceTransition(40)
                    compose.onNodeWithContentDescription("Open lyrics").performClick()
                    advanceTransition(40)
                    compose.onAllNodesWithContentDescription("Close lyrics")[0].performClick()
                    advanceTransition(40)
                    compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
                    advanceTransition(40)
                }
            }
            compose.mainClock.autoAdvance = true
            memory("playback_start")
            val end = SystemClock.uptimeMillis() + 30_000
            while (SystemClock.uptimeMillis() < end) {
                compose.runOnIdle { position.longValue = checkNotNull(engine).currentPosition }
                SystemClock.sleep(250)
            }
            memory("playback_30s")
            compose.runOnIdle {
                check(engine?.isPlaying == true)
                engine?.release()
                engine = null
                playerState.value = PlaybackUiState()
            }
            compose.waitForIdle()
            memory("after_player_disposal")
        } finally {
            compose.mainClock.autoAdvance = true
            compose.runOnIdle { engine?.release(); playerState.value = PlaybackUiState() }
            sessions.quitSafely()
            runBlocking { LocalArtworkReader.clear(app) }
            directory.deleteRecursively()
        }
    }

    private fun advanceTransition(frames: Int) {
        repeat(frames) {
            compose.mainClock.advanceTimeByFrame()
            SystemClock.sleep(16)
        }
    }

    private fun measureFrames(stage: String, thread: HandlerThread, block: () -> Unit) {
        val frames = mutableListOf<Double>()
        val dropped = AtomicInteger()
        val window = compose.activity.window
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, lost ->
            dropped.addAndGet(lost)
            val time = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (time > 0) synchronized(frames) { frames += time / 1_000_000.0 }
        }
        fun compositionChanges() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
        val before = LocalArtworkReader.diagnostics()
        val changes = compositionChanges()
        compose.runOnIdle { window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper)) }
        try {
            block()
            SystemClock.sleep(200)
        } finally {
            compose.runOnIdle { window.removeOnFrameMetricsAvailableListener(listener) }
        }
        Log.i(TAG, "render stage=$stage drops=${dropped.get()} recomposerChanges=${compositionChanges() - changes} ${cacheStats(before)}")
        synchronized(frames) { frames.toList() }.chunked(80).forEach {
            Log.i(TAG, "frames stage=$stage frameMs=${it.joinToString(",")}")
        }
    }

    private fun scroll(bounds: Rect) {
        repeat(4) { swipe ->
            val down = SystemClock.uptimeMillis()
            for (step in 0..24) {
                val distance = step / 48f
                val y = bounds.top + bounds.height * if (swipe % 2 == 0) 0.8f - distance else 0.3f + distance
                val action = when (step) {
                    0 -> MotionEvent.ACTION_DOWN
                    24 -> MotionEvent.ACTION_UP
                    else -> MotionEvent.ACTION_MOVE
                }
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, bounds.center.x, y, 0)
                try {
                    instrumentation.sendPointerSync(event)
                } finally {
                    event.recycle()
                }
                SystemClock.sleep(16)
            }
        }
        compose.waitForIdle()
    }

    private fun fixtureDirectory(): File {
        check(app.packageName == "com.rex.rexy.instrumented")
        return kotlin.io.path.createTempDirectory(app.cacheDir.toPath(), "artwork-benchmark-").toFile()
    }

    private fun cacheStats(before: Map<Diagnostic, Long>): String {
        val changes = LocalArtworkReader.diagnostics().map { (name, count) -> "$name=${count - before.getValue(name)}" }
        return changes.joinToString(" ") + " bitmapKiB=${LocalArtworkReader.cacheSizeBytes() / 1024}"
    }

    private fun memory(stage: String) {
        val runtime = Runtime.getRuntime()
        runtime.gc()
        Log.i(TAG, "memory stage=$stage javaKiB=${(runtime.totalMemory() - runtime.freeMemory()) / 1024} " +
            "nativeKiB=${Debug.getNativeHeapAllocatedSize() / 1024} pssKiB=${Debug.getPss()}")
    }

    private companion object { const val TAG = "RexyArtworkBench" }
}

internal fun baselineEmbeddedPicture(i: Int, noise: Boolean = true): ByteArray {
    val edge = listOf(320, 768, 1600)[i % 3]
    val height = if (i % 4 == 0) edge / 2 else edge
    val random = Random(i)
    val pixels = IntArray(edge * height) { pixel ->
        val shade = if (noise) random.nextInt(45) else (pixel / height / 64 + i) % 45
        Color.rgb((pixel % edge * 190 / edge) + shade, (pixel / edge * 180 / height) + shade, 40 + shade)
    }
    val cover = Bitmap.createBitmap(pixels, edge, height, Bitmap.Config.ARGB_8888)
    val png = i % 4 == 0
    val encoded = ByteArrayOutputStream()
    cover.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 89, encoded)
    cover.recycle()
    return byteArrayOf(0) + (if (png) "image/png" else "image/jpeg").toByteArray() +
        byteArrayOf(0, 3, 0) + encoded.toByteArray()
}

internal suspend fun enableBaselineArtworkCounters(app: Context) {
    LocalArtworkReader.diskSizeBytes(app)
    LocalArtworkReader.javaClass.getDeclaredField("debug").apply { isAccessible = true }.setBoolean(null, true)
}

internal fun writeArtworkFixtures(
    directory: File,
    count: Int,
    lyrics: String? = null,
    extendFirstTrack: Boolean = false,
    artwork: (Int) -> ByteArray = { baselineEmbeddedPicture(it) }
): List<LocalSong> {
    val audio = InstrumentationRegistry.getInstrumentation().context.assets.open("artwork/without-cover.mp3").use { it.readBytes() }
    val tagSize = (6..9).fold(0) { current, i -> (current shl 7) or (audio[i].toInt() and 127) }
    val audioOffset = 10 + tagSize
    return List(count) { i ->
        val picture = artwork(i)
        val lyricFrame = lyrics?.let { byteArrayOf(0) + "eng".toByteArray() + byteArrayOf(0) + it.toByteArray() }
        val file = File(directory, "cover-$i.mp3")
        DataOutputStream(file.outputStream().buffered()).use { output ->
            output.writeBytes("ID3")
            output.write(byteArrayOf(3, 0, 0))
            val size = picture.size + 10 + (lyricFrame?.let { it.size + 10 } ?: 0)
            for (shift in (21 downTo 0 step 7)) output.writeByte((size shr shift) and 127)
            output.writeBytes("APIC")
            output.writeInt(picture.size)
            output.writeShort(0)
            output.write(picture)
            lyricFrame?.let {
                output.writeBytes("USLT")
                output.writeInt(it.size)
                output.writeShort(0)
                output.write(it)
            }
            if (extendFirstTrack && i == 0) {
                // As in IntegratedMediaFixture, omit the Info frame declaring a 400 ms track.
                val offset = audioOffset + 182
                repeat(453) { output.write(audio, offset, audio.size - offset) }
            } else {
                repeat(8) { output.write(audio, audioOffset, audio.size - audioOffset) }
            }
        }
        LocalSong(i.toLong(), "Cover ${i.toString().padStart(2, '0')}", "Fixture", 2_000, Uri.fromFile(file))
    }.also { Log.i("RexyArtworkBench", "fixture tracks=$count fileBytes=${directory.listFiles().orEmpty().sumOf { it.length() }}") }
}
