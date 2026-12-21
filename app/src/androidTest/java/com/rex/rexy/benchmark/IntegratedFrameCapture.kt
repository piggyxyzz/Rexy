package com.rex.rexy.benchmark

import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.os.Trace
import android.util.Log
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.Recomposer
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.LocalArtworkReader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal class IntegratedFrameCapture(private val window: Window, private val count: Int) : AutoCloseable {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val deliveryThread = HandlerThread("integrated-frame-metrics").apply { start() }
    private val delivery = Handler(deliveryThread.looper)
    private val main = Handler(Looper.getMainLooper())
    private val runStackSampling = InstrumentationRegistry.getArguments().getString("integratedStacks") == "true"

    fun measure(stage: String, work: () -> Unit) {
        val frames = mutableListOf<LongArray>()
        var callbacksLost = 0
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, lost ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            callbacksLost += lost
            if (total > 0) frames += longArrayOf(
                total,
                metrics.getMetric(FrameMetrics.DEADLINE),
                metrics.getMetric(FrameMetrics.GPU_DURATION),
                metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION),
                metrics.getMetric(FrameMetrics.DRAW_DURATION),
                metrics.getMetric(FrameMetrics.SYNC_DURATION),
                metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION),
                metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
            )
        }
        val delays = mutableListOf<Long>()
        val heartbeat = object : Runnable {
            var due = SystemClock.uptimeMillis()
            override fun run() {
                val now = SystemClock.uptimeMillis()
                delays += now - due
                due = now + 32
                main.postAtTime(this, due)
            }
        }
        val compositions = compositionChanges()
        val before = LocalArtworkReader.diagnostics()
        val stackCounts = mutableMapOf<String, Int>()
        val sampler = Thread {
            while (!Thread.currentThread().isInterrupted) {
                val stack = main.looper.thread.stackTrace
                if (stack.isNotEmpty() && stack.none { it.methodName == "nativePollOnce" }) {
                    val appFrame = stack.firstOrNull { it.className.startsWith("com.rex.rexy.") }
                    val top = stack.first()
                    val label = "${appFrame ?: top} <- $top"
                    stackCounts[label] = (stackCounts[label] ?: 0) + 1
                }
                try {
                    Thread.sleep(13)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        instrumentation.runOnMainSync {
            window.addOnFrameMetricsAvailableListener(listener, delivery)
            main.post(heartbeat)
        }
        Trace.beginSection("Rexy74/$stage")
        if (runStackSampling) sampler.start()
        try {
            work()
            SystemClock.sleep(500)
        } finally {
            if (runStackSampling) {
                sampler.interrupt()
                sampler.join()
            }
            Trace.endSection()
            instrumentation.runOnMainSync {
                window.removeOnFrameMetricsAvailableListener(listener)
                main.removeCallbacks(heartbeat)
            }
            val drained = CountDownLatch(1)
            delivery.post { drained.countDown() }
            check(drained.await(5, TimeUnit.SECONDS))
            val label = "count=$count stage=$stage"
            val after = LocalArtworkReader.diagnostics()
            Log.i(BASELINE_TAG, "integrated_stage $label lost=$callbacksLost " +
                "recomposerChanges=${compositionChanges() - compositions} maxMainDelayMs=${delays.maxOrNull()} " +
                before.entries.joinToString(" ") { (name, value) ->
                    "$name=${after.getValue(name) - value}"
                })
            frames.chunked(24).forEach { batch ->
                Log.i(BASELINE_TAG, "integrated_frames $label ns=${batch.joinToString(";") { it.joinToString(",") }}")
            }
            stackCounts.entries.sortedByDescending { it.value }.take(12).forEach { (stack, samples) ->
                Log.i(BASELINE_TAG, "integrated_stack $label samples=$samples $stack")
            }
        }
    }

    fun memory(stage: String, collect: Boolean = false) {
        val runtime = Runtime.getRuntime()
        if (collect) runtime.gc()
        val stats = Debug.getRuntimeStats()
        Log.i(BASELINE_TAG, "integrated_memory count=$count stage=$stage requestedGc=$collect " +
            "javaKiB=${(runtime.totalMemory() - runtime.freeMemory()) / 1024} " +
            "nativeKiB=${Debug.getNativeHeapAllocatedSize() / 1024} pssKiB=${Debug.getPss()} " +
            "bitmapKiB=${LocalArtworkReader.cacheSizeBytes() / 1024} " +
            listOf("gc-count", "gc-time", "blocking-gc-count", "blocking-gc-time", "bytes-allocated", "bytes-freed")
                .joinToString(" ") { "$it=${stats["art.gc.$it"]}" })
    }

    override fun close() {
        deliveryThread.quitSafely()
    }

    private fun compositionChanges() = Recomposer.runningRecomposers.value.sumOf { it.changeCount }
}
