package com.rex.rexy.playback

import android.os.Debug
import android.os.SystemClock
import android.util.Log

internal object QueueStartupProfile {
    @Volatile var enabled = false

    inline fun <T> measure(stage: String, count: Int = 0, work: () -> T): T {
        if (!enabled) return work()
        val start = SystemClock.elapsedRealtimeNanos()
        val cpu = Debug.threadCpuTimeNanos()
        try {
            return work()
        } finally {
            Log.i("RexyBaseline", "queue_profile count=$count stage=$stage thread=${Thread.currentThread().name} " +
                "startNs=$start wallMs=${(SystemClock.elapsedRealtimeNanos() - start) / 1e6} " +
                "cpuMs=${(Debug.threadCpuTimeNanos() - cpu) / 1e6}")
        }
    }
}
