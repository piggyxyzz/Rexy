package com.rex.rexy.ui

import android.os.Looper
import android.os.MessageQueue
import androidx.compose.runtime.withFrameNanos
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

// Let the current frame and queued input finish before starting optional network work.
internal suspend fun awaitUiIdle() {
    withFrameNanos { }
    suspendCancellableCoroutine { continuation ->
        val queue = Looper.getMainLooper().queue
        val handler = MessageQueue.IdleHandler {
            continuation.resume(Unit)
            false
        }
        queue.addIdleHandler(handler)
        continuation.invokeOnCancellation { queue.removeIdleHandler(handler) }
    }
}
