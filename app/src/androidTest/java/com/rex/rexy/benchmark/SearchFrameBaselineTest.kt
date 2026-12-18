package com.rex.rexy.benchmark

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.FrameMetrics
import android.view.MotionEvent
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.feature.search.SearchScreen
import com.rex.rexy.feature.search.SearchSession
import com.rex.rexy.ui.theme.RexyTheme
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Rule
import org.junit.Test

class SearchFrameBaselineTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun syntheticSearchAndScroll() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        check(instrumentation.targetContext.packageName == "com.rex.rexy.instrumented")
        val library = mutableStateOf(emptyList<LocalSong>())
        val query = mutableStateOf("")
        val session = SearchSession()
        compose.setContent {
            RexyTheme(darkTheme = true) {
                SearchScreen(
                    library.value, true, false, false, {}, query.value, {}, { _, _ -> },
                    session = session
                )
            }
        }
        val window = compose.activity.window
        val metricsThread = HandlerThread("baseline-frames").apply { start() }
        val querySizes = InstrumentationRegistry.getArguments().getString("baselineUiQuerySizes")
            ?.split(",")?.map(String::toInt)?.toSet()
        val skipScroll = InstrumentationRegistry.getArguments().getString("baselineSkipScroll") == "true"
        try {
            for (count in requestedBaselineSizes()) {
                val songs = baselineSongs(count)
                compose.runOnIdle {
                    query.value = ""
                    library.value = songs
                }
                compose.waitUntil(60_000) { session.browse?.library === songs && session.matches == null }
                val measureQuery = querySizes == null || count in querySizes
                val querySamples = if (measureQuery) 3 else 1
                val latency = List(querySamples) { sample ->
                    var start = 0L
                    compose.runOnIdle {
                        start = SystemClock.elapsedRealtimeNanos()
                        query.value = "Track"
                    }
                    compose.waitUntil(60_000) { session.matches?.songs?.size == count }
                    elapsedMs(start).also {
                        if (sample < querySamples - 1) {
                            compose.runOnIdle { query.value = "" }
                            compose.waitUntil(60_000) { session.matches == null }
                        }
                    }
                }
                if (measureQuery) {
                    Log.i(BASELINE_TAG, "ui count=$count queryMs=${latency.joinToString(",")}")
                }
                if (skipScroll) continue
                compose.onNodeWithText("Songs · $count").assertExists()
                val list = compose.onNode(hasScrollToIndexAction()).fetchSemanticsNode().boundsInRoot

                val frames = mutableListOf<Double>()
                val dropped = AtomicInteger()
                val listener = Window.OnFrameMetricsAvailableListener { _, metrics, lost ->
                    dropped.addAndGet(lost)
                    val nanos = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
                    if (nanos > 0) synchronized(frames) { frames += nanos / 1_000_000.0 }
                }
                compose.runOnIdle { window.addOnFrameMetricsAvailableListener(listener, Handler(metricsThread.looper)) }
                try {
                    repeat(3) {
                        val down = SystemClock.uptimeMillis()
                        for (step in 0..24) {
                            val action = when (step) {
                                0 -> MotionEvent.ACTION_DOWN
                                24 -> MotionEvent.ACTION_UP
                                else -> MotionEvent.ACTION_MOVE
                            }
                            val y = list.top + list.height * (0.8f - step / 48f)
                            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, list.center.x, y, 0)
                            try {
                                instrumentation.sendPointerSync(event)
                            } finally {
                                event.recycle()
                            }
                            SystemClock.sleep(16)
                        }
                        compose.waitForIdle()
                    }
                } finally {
                    compose.runOnIdle { window.removeOnFrameMetricsAvailableListener(listener) }
                }
                val recorded = synchronized(frames) { frames.toList() }
                check(recorded.isNotEmpty())
                Log.i(BASELINE_TAG, "frame_delivery count=$count lost=${dropped.get()}")
                recorded.chunked(100).forEach { batch ->
                    Log.i(BASELINE_TAG, "frames count=$count frameMs=${batch.joinToString(",")}")
                }
            }
        } finally {
            metricsThread.quitSafely()
        }
    }
}
