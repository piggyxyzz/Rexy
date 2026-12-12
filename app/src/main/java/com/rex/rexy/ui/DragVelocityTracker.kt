package com.rex.rexy.ui

import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.util.VelocityTracker

internal class DragVelocityTracker {
    private val tracker = VelocityTracker()
    private var distance = 0f
    private var lastSample: Long? = null

    // Integrating deltas keeps velocity independent of the moving surface's origin.
    fun addDelta(time: Long, previousTime: Long, delta: Float) {
        if (lastSample == null) tracker.addPosition(previousTime, Offset.Zero)
        distance += delta
        tracker.addPosition(time, Offset(distance, 0f))
        lastSample = time
    }

    fun velocity(releaseTime: Long = SystemClock.uptimeMillis()): Float {
        val time = lastSample ?: return 0f
        if (releaseTime - time > 100L) return 0f
        return tracker.calculateVelocity().x
    }
}
