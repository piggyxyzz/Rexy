package com.rex.rexy.playback

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.rex.rexy.data.local.ListeningHistoryStore
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlaybackQueueEntry
import com.rex.rexy.data.local.PlayEventStore

@androidx.annotation.OptIn(UnstableApi::class)
class RexyPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var playEventTracker: PlayEventTracker? = null
    private val saveHandler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private var restorePending = true
    private var applyingRestore = false
    private var playlistChanged = false

    // The player is main-thread confined. Only immutable data crosses to Room.
    // null means there is not yet a queue we can safely persist.
    private var queueSnapshot: List<PlaybackQueueEntry>? = null

    private val positionSaver = object : Runnable {
        override fun run() {
            mediaSession?.player?.let { savePosition(it) }
            saveHandler.postDelayed(this, 5_000L)
        }
    }

    private val persistenceListener = object : Player.Listener {
        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                playlistChanged = true
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            val changed = playlistChanged ||
                (events.contains(Player.EVENT_TIMELINE_CHANGED) &&
                    player.mediaItemCount != queueSnapshot?.size)
            playlistChanged = false
            if (applyingRestore || destroyed) return

            // A user's new queue takes precedence over a pending cold restore.
            if (restorePending) {
                if (player.mediaItemCount == 0) return
                restorePending = false
                captureQueue(player)
                savePosition(player)
                return
            }

            if (changed && (queueSnapshot != null || player.mediaItemCount > 0)) {
                captureQueue(player)
            }

            if (changed ||
                events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
                events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)
            ) {
                savePosition(player)
            }
        }
    }

    private fun captureQueue(player: Player) {
        val entries = ArrayList<PlaybackQueueEntry>(player.mediaItemCount)
        for (i in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(i)
            val uri = item.localConfiguration?.uri
            if (uri == null || item.mediaId.toLongOrNull() == null) {
                queueSnapshot = null
                Log.w("RexyPlayback", "Queue contains an unsupported item")
                return
            }
            entries.add(
                PlaybackQueueEntry(
                    queueIndex = i,
                    mediaId = item.mediaId,
                    uri = uri.toString(),
                    title = item.mediaMetadata.title?.toString().orEmpty(),
                    artist = item.mediaMetadata.artist?.toString().orEmpty(),
                    songKey = item.mediaMetadata.extras?.getString(PLAYBACK_SONG_KEY)
                )
            )
        }
        queueSnapshot = entries.toList()
    }

    private fun savePosition(player: Player) {
        if (restorePending || applyingRestore) return
        val queue = queueSnapshot ?: return
        // Never pair the old queue with a new player's position.
        if (player.mediaItemCount != queue.size) return
        val snapshot = if (queue.isEmpty()) {
            SavedPlayback.Empty
        } else {
            val index = player.currentMediaItemIndex
            if (index !in queue.indices) return
            val current = player.currentMediaItem ?: return
            val saved = queue[index]
            if (current.mediaId != saved.mediaId ||
                current.localConfiguration?.uri?.toString() != saved.uri
            ) return
            SavedPlayback(queue, index, player.currentPosition.coerceAtLeast(0L))
        }
        PlaybackPersistence.save(applicationContext, snapshot)
    }

    private fun restoreQueue(player: ExoPlayer, saved: SavedPlayback?) {
        if (destroyed || !restorePending) return
        restorePending = false
        if (player.mediaItemCount > 0) {
            captureQueue(player)
            savePosition(player)
            return
        }
        // A read failure is not an empty queue: don't erase existing storage.
        if (saved == null) return
        if (saved.queue.isEmpty()) {
            queueSnapshot = emptyList()
            return
        }

        applyingRestore = true
        try {
            val items = saved.queue.map { entry ->
                val listening = saved.listeningSongs[entry.queueIndex]
                MediaItem.Builder()
                    .setMediaId(entry.mediaId)
                    .setUri(Uri.parse(entry.uri))
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(entry.title)
                            .setArtist(entry.artist)
                            .setAlbumTitle(listening?.album)
                            .setExtras(android.os.Bundle().apply {
                                entry.songKey?.let { putString(PLAYBACK_SONG_KEY, it) }
                                listening?.let { putListeningSong(it) }
                                if (entry.queueIndex == saved.currentIndex) putListeningStart(ListeningStart.RESUMED)
                            })
                            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                            .build()
                    )
                    .build()
            }
            player.pause()
            player.setMediaItems(
                items,
                saved.currentIndex.coerceIn(0, items.lastIndex),
                saved.positionMs.coerceAtLeast(0L)
            )
            player.prepare()
            player.pause()
            captureQueue(player)
        } catch (e: Exception) {
            queueSnapshot = null
            Log.w("RexyPlayback", "Could not restore previous playback", e)
        } finally {
            applyingRestore = false
        }
    }

    private var lastRecordedUri: Uri? = null
    private val historyListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!player.isPlaying) return
            val item = player.currentMediaItem ?: return
            val id = item.mediaId.toLongOrNull() ?: return
            val uri = item.localConfiguration?.uri ?: return
            if (uri == lastRecordedUri) return
            lastRecordedUri = uri

            val song = LocalSong(
                id = id,
                title = item.mediaMetadata.title?.toString()
                    ?.takeIf { it.isNotBlank() } ?: "Unknown title",
                artist = item.mediaMetadata.artist?.toString()
                    ?.takeIf { it.isNotBlank() } ?: "Unknown artist",
                durationMs = player.duration.takeIf { it > 0L } ?: 0L,
                uri = uri
            )
            // MusicCollections already queues the write on a background worker.
            ListeningHistoryStore.record(applicationContext, song)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()

        player.addAnalyticsListener(EventLogger())
        // Keep the CPU available during active screen-off playback.
        player.setWakeMode(C.WAKE_MODE_LOCAL)
        RexySleepTimer.attach(player)
        player.addListener(historyListener)
        PlayEventStore.recover(applicationContext)
        val tracker = PlayEventTracker(applicationContext, player)
        playEventTracker = tracker
        player.addListener(tracker)
        player.addListener(persistenceListener)
        mediaSession = MediaSession.Builder(this, ListeningCommandPlayer(player, tracker)).build()

        PlaybackPersistence.load(applicationContext) { snapshot ->
            saveHandler.post {
                if (!destroyed) restoreQueue(player, snapshot)
            }
        }
        saveHandler.postDelayed(positionSaver, 5_000L)
    }

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo
    ): MediaSession? = mediaSession

    override fun onDestroy() {
        destroyed = true
        saveHandler.removeCallbacksAndMessages(null)
        mediaSession?.run {
            // Don't overwrite the previous queue if the async restore never finished.
            if (player.mediaItemCount > 0 || (!restorePending && queueSnapshot != null)) {
                restorePending = false
                captureQueue(player)
                savePosition(player)
            }
            val playback = (player as ForwardingPlayer).wrappedPlayer as ExoPlayer
            RexySleepTimer.detach(playback)
            playEventTracker?.let {
                it.flush()
                playback.removeListener(it)
            }
            playback.removeListener(historyListener)
            playback.removeListener(persistenceListener)
            player.release()
            release()
        }
        playEventTracker = null
        mediaSession = null
        super.onDestroy()
    }
}
