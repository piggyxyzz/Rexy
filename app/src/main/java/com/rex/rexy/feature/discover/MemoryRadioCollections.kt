package com.rex.rexy.feature.discover

import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.playback.DEFAULT_MEMORY_RADIO_ID
import com.rex.rexy.playback.MemoryCatalogSnapshot
import com.rex.rexy.playback.PlayableMemory
import com.rex.rexy.playback.QueueStartupProfile
import java.time.Instant
import java.time.ZonedDateTime
import java.util.UUID

private const val CONTEXTUAL_MOMENT_LIMIT = 12
private const val AFTER_HOURS_TITLE = "After Hours"

internal enum class MemoryCollectionKind(val id: String, val title: String) {
    YourMoments(DEFAULT_MEMORY_RADIO_ID, "Your moments"),
    LookingBack("memory-radio:looking-back", "Looking back"),
    ThisMonth("memory-radio:this-month", "This month"),
    Shuffle("memory-radio:shuffle", "Shuffle memories"),
    OnThisDay("memory-radio:on-this-day", "On This Day"),
    RightNow("memory-radio:right-now", "Right Now")
}

internal data class MemoryCollection(
    val kind: MemoryCollectionKind,
    val memoryIds: List<String>,
    val durationMs: Long,
    val artwork: List<LocalSong>,
    val id: String = kind.id
) {
    val title: String get() = memoryCollectionTitle(id) ?: kind.title
}

internal fun memoryCollectionTitle(id: String): String? = when {
    id.startsWith("${MemoryCollectionKind.OnThisDay.id}:") -> MemoryCollectionKind.OnThisDay.title
    id.startsWith("${MemoryCollectionKind.RightNow.id}:") ->
        rightNowTitle(id.substringAfterLast(':') == DaySlot.Night.name)
    else -> MemoryCollectionKind.entries.firstOrNull { it.id == id }?.title
}

private fun rightNowTitle(afterHours: Boolean) =
    if (afterHours) AFTER_HOURS_TITLE else MemoryCollectionKind.RightNow.title

internal fun memoryCollections(catalog: MemoryCatalogSnapshot, now: ZonedDateTime): List<MemoryCollection> =
    QueueStartupProfile.measure("memory_collections", catalog.moments.size) {
        if (catalog.moments.isEmpty()) return@measure emptyList()
        val startOfMonth = now.toLocalDate().withDayOfMonth(1)
        val start = startOfMonth.atStartOfDay(now.zone).toInstant().toEpochMilli()
        val end = startOfMonth.plusMonths(1).atStartOfDay(now.zone).toInstant().toEpochMilli()
        val newest = catalog.moments.sortedWith(
            compareByDescending<PlayableMemory> { it.memory.createdAtMs }.thenBy { it.memory.id }
        )
        val older = newest.filter { it.memory.createdAtMs < start }
        val month = newest.filter { it.memory.createdAtMs in start until end }
        val all = memoryCollection(MemoryCollectionKind.YourMoments, newest)
        buildList {
            add(all)
            if (older.size >= 2 && (older.size < newest.size || newest.size >= 3)) {
                add(memoryCollection(MemoryCollectionKind.LookingBack, older.sortedWith(
                    compareBy<PlayableMemory> { it.memory.createdAtMs }.thenBy { it.memory.id }
                )))
            }
            if (month.isNotEmpty() && month.size < newest.size) {
                add(memoryCollection(MemoryCollectionKind.ThisMonth, month))
            }
            if (newest.size >= 3) {
                val shuffle = MemoryCollectionKind.Shuffle
                add(all.copy(kind = shuffle, id = shuffle.id))
            }
            addContextualCollections(newest, now)
        }
    }

private fun MutableList<MemoryCollection>.addContextualCollections(
    newest: List<PlayableMemory>,
    now: ZonedDateTime
) {
    if (newest.size < 2) return
    val today = now.toLocalDate()
    val nowMs = now.toInstant().toEpochMilli()
    val slot = slotFor(now.hour)
    val anniversaries = ArrayList<PlayableMemory>(CONTEXTUAL_MOMENT_LIMIT)
    val sameSlot = ArrayList<PlayableMemory>(CONTEXTUAL_MOMENT_LIMIT)
    for (moment in newest) {
        val savedAt = moment.memory.createdAtMs
        if (savedAt > nowMs) continue
        val local = Instant.ofEpochMilli(savedAt).atZone(now.zone)
        val date = local.toLocalDate()
        if (date.year < today.year && date.month == today.month && date.dayOfMonth == today.dayOfMonth &&
            anniversaries.size < CONTEXTUAL_MOMENT_LIMIT
        ) anniversaries.add(moment)
        if (date.isBefore(today) && slotFor(local.hour) == slot && sameSlot.size < CONTEXTUAL_MOMENT_LIMIT) {
            sameSlot.add(moment)
        }
        if (anniversaries.size == CONTEXTUAL_MOMENT_LIMIT && sameSlot.size == CONTEXTUAL_MOMENT_LIMIT) break
    }

    val anniversary = MemoryCollectionKind.OnThisDay
    val rightNow = MemoryCollectionKind.RightNow
    if (anniversaries.isNotEmpty()) {
        addContextual(memoryCollection(anniversary, anniversaries, contextId(anniversary, "$today|${now.zone.id}")))
    }
    if (sameSlot.isNotEmpty()) {
        val periodStartHour = if (now.hour < DaySlot.Morning.startHour) 0 else slot.startHour
        val context = "${today.atTime(periodStartHour, 0)}|${now.zone.id}"
        val id = "${contextId(rightNow, context)}:${slot.name}"
        addContextual(memoryCollection(rightNow, sameSlot, id))
    }
}

// Collection IDs also reach MediaSession. Keep the local date and timezone out of the metadata.
private fun contextId(kind: MemoryCollectionKind, context: String): String =
    "${kind.id}:${UUID.nameUUIDFromBytes(context.toByteArray(Charsets.UTF_8))}"

private fun MutableList<MemoryCollection>.addContextual(collection: MemoryCollection) {
    val ids = collection.memoryIds.toSet()
    if (none { it.memoryIds.size == ids.size && it.memoryIds.all(ids::contains) }) {
        val index = if (getOrNull(1)?.kind == MemoryCollectionKind.OnThisDay) 2 else 1
        add(index, collection)
    }
}

private fun memoryCollection(
    kind: MemoryCollectionKind,
    moments: List<PlayableMemory>,
    id: String = kind.id
): MemoryCollection =
    MemoryCollection(
        kind,
        moments.map { it.segment.memoryId },
        moments.sumOf { it.segment.durationMs },
        moments.asSequence().map { it.song }.distinctBy { it.uri }.distinctBy { it.displayAlbumKey }.take(2).toList(),
        id
    )
