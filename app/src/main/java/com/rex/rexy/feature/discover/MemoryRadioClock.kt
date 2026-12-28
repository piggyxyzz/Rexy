package com.rex.rexy.feature.discover

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import java.time.Duration
import java.time.Instant
import java.time.ZonedDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transformLatest

internal fun memoryRadioClock(context: Context, now: () -> ZonedDateTime): Flow<ZonedDateTime> =
    memoryRadioClock(calendarChanges(context), now)

private fun calendarChanges(context: Context): Flow<Unit> = callbackFlow {
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) { trySend(Unit) }
    }
    ContextCompat.registerReceiver(context, receiver, IntentFilter().apply {
        addAction(Intent.ACTION_DATE_CHANGED)
        addAction(Intent.ACTION_TIME_CHANGED)
        addAction(Intent.ACTION_TIMEZONE_CHANGED)
    }, ContextCompat.RECEIVER_EXPORTED)
    trySend(Unit)
    awaitClose { context.unregisterReceiver(receiver) }
}.conflate()

@OptIn(ExperimentalCoroutinesApi::class)
internal fun memoryRadioClock(changes: Flow<Unit>, now: () -> ZonedDateTime): Flow<ZonedDateTime> =
    changes.transformLatest {
        while (true) {
            val time = now()
            emit(time)
            val wait = Duration.between(time.toInstant(), nextMemoryRadioBoundary(time))
            delay(wait.toMillis().coerceAtLeast(1L))
        }
    }

internal fun nextMemoryRadioBoundary(now: ZonedDateTime): Instant {
    val date = now.toLocalDate()
    val slotStart = DaySlot.entries.firstOrNull { it.startHour > now.hour }
    val boundary = slotStart?.let { date.atTime(it.startHour, 0) } ?: date.plusDays(1).atStartOfDay()
    val next = ZonedDateTime.ofLocal(boundary, now.zone, now.offset).toInstant()
    // A clock jump can cross a slot boundary or repeat an earlier local date or slot.
    val transition = now.zone.rules.nextTransition(now.toInstant())?.instant
    return if (transition == null) next else minOf(next, transition)
}
