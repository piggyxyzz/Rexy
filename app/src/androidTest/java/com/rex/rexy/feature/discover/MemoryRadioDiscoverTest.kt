package com.rex.rexy.feature.discover

import android.net.Uri
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.SongMemory
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.playback.MemoryCatalogSnapshot
import com.rex.rexy.playback.resolveMemory
import com.rex.rexy.ui.theme.RexyTheme
import com.rex.rexy.ui.navigation.RexyTab
import com.rex.rexy.ui.navigation.RexyTabContent
import java.time.ZonedDateTime
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class MemoryRadioDiscoverTest {
    @get:Rule val compose = createComposeRule()

    private val song = LocalSong(10, "Fixture", "Artist", 60_000, Uri.parse("content://fixture/10"))
    private val now = ZonedDateTime.parse("2026-03-17T09:00:00+05:45[Asia/Kathmandu]")

    private fun memory(id: String, date: String, position: Long?) = SongMemory(
        id, song.stableKey, song.title, song.artist, song.album, song.durationMs, "",
        ZonedDateTime.parse(date).toInstant().toEpochMilli(), 0L, position
    )

    @Test fun ordersAndCountsPlayableSegmentsAtCalendarAndClipBoundaries() {
        val end = memory("end", "2026-02-28T23:59:59.999+05:45", 60_000)
        val intro = memory("intro", "2026-03-01T00:00:00+05:45", 0)
        val middle = memory("middle", "2026-01-01T00:00:00+05:45", 30_000)
        val invalid = memory("invalid", "2026-03-02T00:00:00+05:45", 65_000)
        assertNull(resolveMemory(invalid, song, 60_000))
        assertNull(resolveMemory(intro.copy(playbackPositionMs = null), song, 60_000))
        assertNull(resolveMemory(intro, song, 58_000))

        val moments = listOf(end, invalid, middle, intro).mapNotNull { resolveMemory(it, song, 60_000) }
        val results = memoryCollections(MemoryCatalogSnapshot(4, moments), now).associateBy { it.kind }
        val all = results.getValue(MemoryCollectionKind.YourMoments)
        val older = results.getValue(MemoryCollectionKind.LookingBack)
        val month = results.getValue(MemoryCollectionKind.ThisMonth)
        assertEquals(listOf("intro", "end", "middle"), all.memoryIds)
        assertEquals(listOf("middle", "end"), older.memoryIds)
        assertEquals(listOf("intro"), month.memoryIds)
        assertEquals(30_000L, all.durationMs)
        assertEquals(20_000L, older.durationMs)
        assertEquals(10_000L, month.durationMs)
        assertEquals(1, all.artwork.size)
        assertEquals(all.memoryIds.toSet(), results.getValue(MemoryCollectionKind.Shuffle).memoryIds.toSet())

        assertTrue(memoryCollections(MemoryCatalogSnapshot(4, emptyList()), now).isEmpty())
        assertEquals(listOf(MemoryCollectionKind.YourMoments),
            memoryCollections(MemoryCatalogSnapshot(1, moments.take(1)), now).map { it.kind })
        assertEquals(listOf(MemoryCollectionKind.YourMoments),
            memoryCollections(MemoryCatalogSnapshot(2, moments.take(2)), now).map { it.kind })
        assertTrue(memoryCollections(MemoryCatalogSnapshot(3, moments), now.plusMonths(1))
            .none { it.kind == MemoryCollectionKind.ThisMonth })
    }

    @Test fun discoverKeepsExistingSectionsAndExposesPlaybackActionsInBothAppearances() {
        val dark = mutableStateOf(false)
        val active = mutableStateOf<String?>(null)
        val playing = mutableStateOf(false)
        val permission = mutableStateOf(true)
        val tab = mutableStateOf(RexyTab.Discover)
        var opens = 0
        val collection = MemoryCollection(MemoryCollectionKind.YourMoments, listOf("moment"), 10_000, listOf(song))
        compose.setContent {
            RexyTheme(darkTheme = dark.value) {
                RexyTabContent(tab.value) { destination ->
                    if (destination != RexyTab.Discover) {
                        Text(destination.name)
                    } else {
                        DiscoverScreen(
                            hasSongs = true,
                            picks = DiscoverPicks.Ready(emptyList(), null, emptyList(), listOf(song)),
                            permissionGranted = permission.value,
                            isLoading = false,
                            hasError = false,
                            onRequestMusicPermission = {},
                            onSongSelected = { _, _ -> },
                            mostPlayed = listOf(song.copy(title = "Ranked fixture")),
                            onOpenMostPlayed = { opens++ },
                            onExploreLibrary = {},
                            onMostPlayedSongSelected = {},
                            scrollState = rememberScrollState(),
                            memoryRadio = {
                                MemoryRadioSection(MemoryRadioContent(listOf(collection)), active.value, playing.value) {
                                    assertEquals(listOf("moment"), it.memoryIds)
                                    active.value = it.kind.id
                                    playing.value = !playing.value
                                }
                            }
                        )
                    }
                }
            }
        }

        compose.onNodeWithText("Memory Radio").assert(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        ).assertIsDisplayed()
        compose.onNodeWithText("1 moment · 0:10").assertIsDisplayed()
        compose.onNodeWithContentDescription("Play Your moments").assertHasClickAction().performClick()
        compose.onNodeWithContentDescription("Pause Your moments").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Playing")
        ).performClick()
        compose.runOnIdle { dark.value = true }
        compose.onNodeWithContentDescription("Resume Your moments").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Paused")
        ).assertIsDisplayed()
        compose.onNodeWithText("Most Played").assertExists()
        compose.onNodeWithText("Deep listens").assertExists()
        compose.runOnIdle { tab.value = RexyTab.Home }
        compose.onNodeWithText("Memory Radio").assertDoesNotExist()
        compose.runOnIdle { tab.value = RexyTab.Discover }
        compose.onNodeWithContentDescription("Resume Your moments").assertIsDisplayed()
        compose.runOnIdle { permission.value = false }
        compose.onNodeWithText("Memory Radio").assertDoesNotExist()
        compose.runOnIdle { permission.value = true }
        compose.onNodeWithContentDescription("Resume Your moments").assertIsDisplayed()
        compose.onNodeWithText("Most Played").performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test fun afterHoursKeepsAccessibleActionsWhenTheActiveNightIsReplaced() {
        val records = listOf(
            memory("old night", "2026-03-16T23:30+05:45", 30_000),
            memory("new night", "2026-03-17T22:30+05:45", 30_000),
            memory("other", "2026-03-16T13:00+05:45", 30_000)
        ).mapNotNull { resolveMemory(it, song, song.durationMs) }
        val oldNight = ZonedDateTime.parse("2026-03-17T23:00+05:45[Asia/Kathmandu]")
        val data = MemoryCatalogSnapshot(records.size, records)
        val first = memoryCollections(data, oldNight).single { it.kind == MemoryCollectionKind.RightNow }
        val replacement = memoryCollections(data, oldNight.plusHours(1)).single { it.kind == MemoryCollectionKind.RightNow }
        val shown = mutableStateOf(first)
        val active = mutableStateOf<String?>(null)
        val dark = mutableStateOf(false)
        compose.setContent {
            RexyTheme(darkTheme = dark.value) {
                MemoryRadioSection(MemoryRadioContent(listOf(shown.value)), active.value, active.value != null) {
                    active.value = it.id
                }
            }
        }

        compose.onNodeWithContentDescription("Play After Hours").assertIsDisplayed()
            .assertIsEnabled().assertHasClickAction().assertTouchHeightIsEqualTo(48.dp).performClick()
        compose.onNodeWithContentDescription("Pause After Hours").assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Playing")
        )
        compose.runOnIdle {
            shown.value = replacement
            dark.value = true
        }
        compose.onNodeWithText("Playing · After Hours").assertIsDisplayed()
        compose.onNodeWithContentDescription("Play After Hours").assertIsDisplayed().assertHasClickAction().performClick()
        compose.runOnIdle { assertEquals(replacement.id, active.value) }
        compose.onNodeWithContentDescription("Pause After Hours").assertIsDisplayed()
        compose.onNodeWithText("Playing · After Hours").assertDoesNotExist()
    }

    @Test fun contextualClockResamplesWhenDiscoverReturnsAndTheAppResumes() {
        val visible = mutableStateOf(true)
        val reads = AtomicInteger()
        val clock = {
            reads.incrementAndGet()
            now
        }
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
        compose.runOnUiThread { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.setContent { rememberMemoryRadioContent(true, visible.value, owner.lifecycle, clock) }
        compose.waitUntil(5_000) { reads.get() == 1 }
        compose.runOnIdle { visible.value = false }
        compose.waitForIdle()
        compose.runOnIdle { visible.value = true }
        compose.waitUntil(5_000) { reads.get() == 2 }
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.CREATED }
        compose.waitForIdle()
        compose.runOnIdle { owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.waitUntil(5_000) { reads.get() == 3 }
    }
}
