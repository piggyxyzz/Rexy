package com.rex.rexy.benchmark

import android.content.ComponentName
import android.graphics.Rect
import android.os.Build
import android.os.Debug
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.MainActivity
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.data.local.hasMusicReadPermission
import com.rex.rexy.data.settings.Appearance
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.feature.onboarding.OnboardingStage
import com.rex.rexy.feature.onboarding.OnboardingState
import com.rex.rexy.playback.QueueStartupProfile
import com.rex.rexy.playback.RexyPlaybackService
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Test

class IntegratedAppBaselineTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val arguments = InstrumentationRegistry.getArguments()
    private val automation by lazy { instrumentation.uiAutomation }
    private val size by lazy { app.resources.displayMetrics }
    private val count = arguments.getString("baselineSizes")?.toInt() ?: 1_000
    private val appearance = arguments.getString("integratedAppearance")?.let(Appearance::valueOf) ?: Appearance.Dark

    @Test fun fullAppJourneys() {
        check(count in baselineSizes)
        check(app.hasMusicReadPermission()) { "Grant audio permission to the isolated benchmark app for this secondary user." }
        for (scale in listOf("animator_duration_scale", "transition_animation_scale", "window_animation_scale")) {
            check(Settings.Global.getFloat(app.contentResolver, scale, 1f) == 1f) { "Record with $scale at 1x." }
        }
        IntegratedMediaFixture(app).use { fixture ->
            OnboardingState.save(app, OnboardingStage.Complete)
            RexySettings.setAppearance(app, appearance)
            RexySettings.setAutoFetchLyrics(app, false)
            runBlocking {
                fixture.populate(count)
                LocalArtworkReader.clear(app)
                if (arguments.getString("integratedStacks") == "true") enableBaselineArtworkCounters(app)
            }
            Log.i(BASELINE_TAG, "integrated_run count=$count appearance=$appearance viewport=${size.widthPixels}x${size.heightPixels}")
            val launch = SystemClock.elapsedRealtimeNanos()
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                var window: android.view.Window? = null
                activity.onActivity { window = it.window }
                IntegratedFrameCapture(checkNotNull(window), count).use { capture ->
                    await("Recently Played")
                    latency("launch_to_home_heading", launch)
                    exercise(capture, activity)
                }
            }
        }
    }

    private fun exercise(capture: IntegratedFrameCapture, activity: ActivityScenario<MainActivity>) {
        capture.measure("library_open_and_songs") {
            navigate("Library", "Playlists")
            navigate("Songs", "$count songs on this device")
            await(IntegratedMediaFixture.title(0))
        }
        capture.memory("library_ready", collect = true)
        val token = SessionToken(app, ComponentName(app, RexyPlaybackService::class.java))
        val controllerFuture = MediaController.Builder(app, token).buildAsync()
        val controller = controllerFuture.get(15, TimeUnit.SECONDS)
        val continuity = PlaybackContinuity(controller)
        try {
            QueueStartupProfile.enabled = arguments.getString("queueProfile") == "true"
            capture.measure("play_full_library") {
                val before = startupStats()
                val start = tap("Play", exact = true)
                val deadline = SystemClock.uptimeMillis() + 20_000
                while (!continuity.isPlaying() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(20)
                check(continuity.isPlaying()) { "Playback did not start." }
                latency("play_to_session_playing", start)
                val after = startupStats()
                Log.i(BASELINE_TAG, "queue_startup_runtime count=$count " +
                    before.entries.joinToString(" ") { (metric, value) -> "$metric=${after.getValue(metric) - value}" })
                continuity.start(count)
            }
            capture.measure("songs_cold_scroll") { listScroll() }
            capture.measure("songs_warm_scroll") { listScroll() }
            if (arguments.getString("queueOnly") == "true") {
                SystemClock.sleep(15_000)
                continuity.verify()
                return
            }
            back()
            await("Playlists")
            capture.measure("playlist_navigation") {
                navigate("Playlists", "Archive Playlist 12")
                navigate("Archive Playlist 12", "Shuffle")
                listScroll()
                back()
                await("Archive Playlist 12")
                back()
                await("Songs")
            }
            capture.measure("home") {
                navigate("Home", "Recently Played")
                swipe(.72f, .28f, .25f, .28f)
                listScroll()
            }
            capture.measure("discover") {
                navigate("Discover", "Rediscover")
                swipe(.75f, .29f, .25f, .29f)
                listScroll()
            }
            capture.measure("search") {
                navigate("Search", "Songs, artists, albums")
                tap("Songs, artists, albums")
                val start = SystemClock.elapsedRealtimeNanos()
                shell("input text Archive%sTrack")
                await("Songs · $count")
                latency("search_text_to_results", start)
                back()
                listScroll()
            }
            capture.measure("player_expand_gesture") {
                val mini = await(IntegratedMediaFixture.title(0), minY = size.heightPixels * 3 / 4)
                val start = SystemClock.elapsedRealtimeNanos()
                val y = mini.centerY().toFloat() / size.heightPixels
                swipe(.4f, y, .4f, y - .56f)
                await("Open lyrics")
                latency("player_gesture_to_controls", start)
            }
            capture.measure("lyrics") {
                navigate("Open lyrics", "Archive lyric line", exactDestination = false)
                swipe(.5f, .65f, .5f, .32f)
                swipe(.5f, .32f, .5f, .65f)
                tap("Close lyrics")
                await("Open lyrics")
            }
            capture.measure("queue") {
                navigate("Open Up Next queue", "Queue")
                swipe(.5f, .68f, .5f, .38f)
                swipe(.5f, .38f, .5f, .68f)
                val header = await("Queue")
                val y = (header.top - header.height() / 2).toFloat() / size.heightPixels
                swipe(.5f, y, .5f, (y + .55f).coerceAtMost(.9f))
                await("Open Up Next queue")
            }
            capture.measure("sleep_timer_sheet") {
                navigate("Open sleep timer", "Sleep timer")
                back()
                await("Open sleep timer")
            }
            capture.measure("player_collapse") {
                // Use a stationary destination. The mini player and search results share the same title.
                navigate("Collapse player", "Search lyrics")
            }
            capture.memory("before_soak", collect = true)
            val soak = arguments.getString("integratedSoakSeconds")?.toLong() ?: 60
            val end = SystemClock.uptimeMillis() + soak * 1_000
            capture.measure("playback_soak") {
                while (SystemClock.uptimeMillis() < end) {
                    navigate("Home", "Recently Played")
                    swipe(.72f, .28f, .25f, .28f)
                    SystemClock.sleep(700)
                    navigate("Discover", "Rediscover")
                    swipe(.75f, .29f, .25f, .29f)
                    continuity.verify()
                    SystemClock.sleep(1000)
                }
            }
            capture.memory("after_soak")
            continuity.verify()
            capture.memory("after_soak_gc", collect = true)
            val backgroundSeconds = arguments.getString("integratedBackgroundSeconds")?.toLong() ?: 0
            if (backgroundSeconds > 0) {
                activity.moveToState(Lifecycle.State.CREATED)
                SystemClock.sleep(backgroundSeconds * 1_000)
                continuity.verify()
                activity.moveToState(Lifecycle.State.RESUMED)
                await(if (soak > 0) "Rediscover" else "Search lyrics")
                continuity.verify()
                capture.memory("after_resume", collect = true)
            }
        } finally {
            QueueStartupProfile.enabled = false
            instrumentation.runOnMainSync { controller.pause(); controller.release() }
        }
    }

    private fun startupStats(): Map<String, Long> {
        val stats = Debug.getRuntimeStats()
        return listOf("bytes-allocated", "bytes-freed", "gc-count", "gc-time", "blocking-gc-count", "blocking-gc-time")
            .associateWith { checkNotNull(stats["art.gc.$it"]).toLong() }
    }

    private inner class PlaybackContinuity(private val controller: MediaController) : Player.Listener {
        private var interruptions = 0
        private var timelineChanges = 0
        private var launchTime = 0L
        private var position = 0L
        private var expected = 0

        fun isPlaying(): Boolean {
            var playing = false
            instrumentation.runOnMainSync { playing = controller.isPlaying }
            return playing
        }

        fun start(queueSize: Int) = instrumentation.runOnMainSync {
            expected = queueSize
            check(controller.mediaItemCount == expected) { "Expected $expected queue items, got ${controller.mediaItemCount}." }
            launchTime = SystemClock.elapsedRealtime()
            position = controller.currentPosition
            controller.addListener(this)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) interruptions++
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (controller.mediaItemCount != expected) timelineChanges++
        }

        fun verify() = instrumentation.runOnMainSync {
            val wall = SystemClock.elapsedRealtime() - launchTime
            val progressed = controller.currentPosition - position
            Log.i(BASELINE_TAG, "integrated_playback count=$count wallMs=$wall progressMs=$progressed " +
                "interruptions=$interruptions queueChanges=$timelineChanges index=${controller.currentMediaItemIndex}")
            check(controller.isPlaying && interruptions == 0 && timelineChanges == 0 &&
                controller.currentMediaItemIndex == 0 && kotlin.math.abs(wall - progressed) < 1_000)
        }
    }

    private fun navigate(control: String, destination: String, exactDestination: Boolean = true) {
        val isTab = control in setOf("Home", "Discover", "Search", "Library")
        val minY = if (isTab) size.heightPixels * 4 / 5 else 0
        val start = tap(control, minY = minY)
        if (findVisible(destination, exactDestination, 0, 1500) == null) {
            Log.i(BASELINE_TAG, "integrated_first_tap_timeout count=$count control=$control")
            if (isTab || (control == "Open lyrics" && findVisible(control, true, 0, 200) != null)) {
                tap(control, minY = minY)
            }
        }
        await(destination, exact = exactDestination)
        latency(control.replace(' ', '_').lowercase(java.util.Locale.ROOT), start)
    }

    private fun latency(stage: String, start: Long) =
        Log.i(BASELINE_TAG, "integrated_latency count=$count stage=$stage ms=${elapsedMs(start)}")

    private fun tap(label: String, exact: Boolean = true, minY: Int = 0): Long {
        // Controls can move between the first visible animation frame and the tap.
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache()
        val bounds = await(label, exact, minY)
        Log.i(BASELINE_TAG, "integrated_tap control=$label bounds=$bounds")
        val start = SystemClock.elapsedRealtimeNanos()
        val down = SystemClock.uptimeMillis()
        pointer(down, MotionEvent.ACTION_DOWN, bounds.centerX().toFloat(), bounds.centerY().toFloat())
        pointer(down, MotionEvent.ACTION_UP, bounds.centerX().toFloat(), bounds.centerY().toFloat())
        return start
    }

    private fun await(label: String, exact: Boolean = true, minY: Int = 0): Rect {
        val visible = linkedSetOf<String>()
        return findVisible(label, exact, minY, 15_000, visible)
            ?: error("Timed out waiting for '$label'. Visible labels: ${visible.take(45)}")
    }

    private fun findVisible(
        label: String, exact: Boolean, minY: Int, timeoutMs: Long, visible: MutableSet<String> = linkedSetOf()
    ): Rect? {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < end) {
            visible.clear()
            val root = automation.rootInActiveWindow
            if (root?.packageName?.toString() == app.packageName) {
                find(root, label, exact, minY, visible)?.let { return it }
            }
            SystemClock.sleep(50)
        }
        return null
    }

    private fun find(
        node: AccessibilityNodeInfo, label: String, exact: Boolean, minY: Int, visible: MutableSet<String>
    ): Rect? {
        if (node.isVisibleToUser) {
            val values = listOfNotNull(node.text?.toString(), node.contentDescription?.toString())
            visible.addAll(values)
            if (node.isEnabled && values.any { if (exact) it == label else label in it }) {
                val bounds = Rect().also(node::getBoundsInScreen)
                if (!bounds.isEmpty && bounds.centerY() >= minY) return bounds
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            find(child, label, exact, minY, visible)?.let { return it }
        }
        return null
    }

    private fun back() {
        shell("input keyevent KEYCODE_BACK")
    }

    private fun listScroll() {
        repeat(2) { swipe(.5f, .7f, .5f, .28f) }
        repeat(2) { swipe(.5f, .28f, .5f, .7f) }
    }

    private fun swipe(x1: Float, y1: Float, x2: Float, y2: Float) {
        val down = SystemClock.uptimeMillis()
        for (step in 0..24) {
            val action = when (step) {
                0 -> MotionEvent.ACTION_DOWN
                24 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val fraction = step / 24f
            pointer(down, action, (x1 + (x2 - x1) * fraction) * size.widthPixels,
                (y1 + (y2 - y1) * fraction) * size.heightPixels)
            SystemClock.sleep(16)
        }
    }

    private fun pointer(down: Long, action: Int, x: Float, y: Float) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
        try {
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            check(automation.injectInputEvent(event, true)) { "Touch injection failed." }
        } finally {
            event.recycle()
        }
    }

    private fun shell(command: String) = automation.executeShellCommand(command).use { descriptor ->
        java.io.FileInputStream(descriptor.fileDescriptor).use { it.readBytes() }
    }
}
