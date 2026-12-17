package com.rex.rexy.playback

import java.util.TreeMap

/** A bounded union of observed playback spans. At capacity, disjoint spans are omitted. */
internal class HeardContent {
    private val ranges = TreeMap<Long, Long>()
    var uniqueMs = 0L
        private set

    fun add(fromMs: Long, toMs: Long) {
        if (toMs <= fromMs) return
        val previous = ranges.floorEntry(fromMs)?.takeIf { it.value >= fromMs }
        val next = ranges.ceilingEntry(fromMs)
        if (previous == null && (next == null || next.key > toMs) && ranges.size >= MAX_RANGES) return

        val start = previous?.key ?: fromMs
        var end = toMs
        var joined = previous ?: next
        while (joined != null && joined.key <= end) {
            end = maxOf(end, joined.value)
            uniqueMs -= joined.value - joined.key
            ranges.remove(joined.key)
            joined = ranges.ceilingEntry(start)
        }
        ranges[start] = end
        uniqueMs += end - start
    }

    fun clear() {
        ranges.clear()
        uniqueMs = 0
    }

    private companion object {
        const val MAX_RANGES = 128
    }
}
