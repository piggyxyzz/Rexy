package com.rex.rexy.playback

import android.net.Uri
import android.os.Bundle
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaLibraryInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.SongMemory
import com.rex.rexy.data.local.stableKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class PlaybackSessionPrivacyTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext
    private val version = MediaLibraryInfo.INTERFACE_VERSION

    private fun controller(uid: Int, trusted: Boolean, hints: Bundle = Bundle.EMPTY) =
        MediaSession.ControllerInfo.createTestOnlyControllerInfo(
            app.packageName, 1, uid, MediaLibraryInfo.VERSION_INT, version, trusted, hints, true
        )

    private fun withSession(test: (MediaSession) -> Unit) = instrumentation.runOnMainSync {
        val player = createPlaybackPlayer(app)
        val session = MediaSession.Builder(app, player).setCallback(PlaybackSessionCallback).build()
        try {
            test(session)
        } finally {
            session.release()
            player.release()
        }
    }

    private fun assertTransportAccess(result: MediaSession.ConnectionResult) {
        assertTrue(result.isAccepted)
        val commands = result.availablePlayerCommands
        assertTrue(commands.contains(Player.COMMAND_PLAY_PAUSE))
        assertTrue(commands.contains(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM))
        assertTrue(commands.contains(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM))
        assertTrue(commands.contains(Player.COMMAND_GET_METADATA))
        assertTrue(commands.contains(Player.COMMAND_GET_TIMELINE))
        assertFalse(commands.contains(Player.COMMAND_GET_TRACKS))
        assertFalse(commands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS))
        assertFalse(commands.contains(Player.COMMAND_SET_MEDIA_ITEM))
        assertFalse(commands.contains(Player.COMMAND_SET_PLAYLIST_METADATA))
    }

    @Test fun platformNotificationKeepsTransportWithoutSourceChanges() = withSession { session ->
        val notification = controller(Process.myUid(), true, Bundle().apply {
            putBoolean(MediaController.KEY_MEDIA_NOTIFICATION_CONTROLLER_FLAG, true)
        })
        assertTrue(session.isMediaNotificationController(notification))
        assertTransportAccess(PlaybackSessionCallback.onConnectAsync(session, notification).get())
    }

    @Test fun onlyRexyCanSupplyItemsAndUntrustedControllersCannotReadTheQueue() = withSession { session ->
        fun connect(uid: Int, trusted: Boolean) = PlaybackSessionCallback
            .onConnectAsync(session, controller(uid, trusted)).get()
        val otherUid = Process.myUid() + 1
        assertFalse(connect(otherUid, false).isAccepted)
        assertTransportAccess(connect(otherUid, true))
        val local = connect(Process.myUid(), true)
        assertEquals(MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS, local.availablePlayerCommands)
    }

    @Test fun controllerRequestRetainsLocalIdentityWithoutPublishingIt() = withSession { session ->
        val song = LocalSong(7, "Title", "Artist", 42_000, Uri.parse("content://media/test/7"),
            "Album", mediaVolume = "volume", persistentKey = "original")
        val prepared = buildPlaybackItems(listOf(song), "private collection", 0, ListeningStart.MANUAL_SELECTION).single()
        val request = MediaItem.fromBundle(prepared.toPlaybackRequest().toBundleIncludeLocalConfiguration(version), version)
        val resolved = PlaybackSessionCallback.onSetMediaItems(
            session, controller(Process.myUid(), true), listOf(request), 0, 0
        ).get().mediaItems.single()
        for (item in listOf(prepared, resolved)) {
            assertEquals(song.uri, item.localConfiguration?.uri)
            assertEquals(song.stableKey, item.playbackExtras?.getString(PLAYBACK_SONG_KEY))
            assertEquals("volume", item.playbackExtras?.getString(PLAYBACK_MEDIA_VOLUME))
            assertEquals(prepared.queueEntryId, item.queueEntryId)
            assertNull(item.mediaMetadata.extras)
            assertNull(item.requestMetadata.extras)
            val remote = MediaItem.fromBundle(item.toBundle(version), version)
            assertEquals(song.title, remote.mediaMetadata.title)
            assertEquals(song.artist, remote.mediaMetadata.artist)
            assertEquals(song.album, remote.mediaMetadata.albumTitle)
            assertNull(remote.localConfiguration)
            assertNull(remote.playbackExtras)
        }
    }

    @Test fun memoryRadioKeepsItsSavedIdAndNoteOutOfPublishedItems() = runBlocking {
        val song = LocalSong(8, "Title", "Artist", 60_000, Uri.parse("content://media/test/8"))
        val memory = SongMemory("saved-id", song.stableKey, song.title, song.artist, song.album,
            song.durationMs, "private note", 1, 1, 15_000)
        val segment = MemorySegment(memory.id, memory.songKey, 10_000, 25_000, memory.text)
        val moment = PlayableMemory(memory, song, segment, null)
        val item = memoryRadioSources(app, "collection", listOf(moment)).single().mediaItem
        assertEquals(song.id, item.sourceSongId)
        assertEquals(memory.id, item.queueEntryId)
        assertEquals(segment.copy(note = ""), item.memorySegment())
        val remote = MediaItem.fromBundle(item.toBundle(version), version)
        assertEquals(song.title, remote.mediaMetadata.title)
        assertFalse(remote.mediaId.contains(memory.id))
        assertNull(remote.mediaMetadata.extras)
        assertNull(remote.requestMetadata.extras)
        assertNull(remote.memorySegment())
    }
}
