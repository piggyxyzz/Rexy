package com.rex.rexy.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.rex.rexy.BuildConfig
import com.rex.rexy.data.local.ListeningHistoryStore
import com.rex.rexy.data.local.ListeningStart
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.PlayEventStore
import com.rex.rexy.data.local.hasMusicReadPermission
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.util.UUID

@androidx.annotation.OptIn(UnstableApi::class)
class RexyPlaybackService : MediaSessionService() {
    internal companion object {
        // The app and service share the main application looper. Sources are built
        // independently before handing them to the live player here.
        var instance: RexyPlaybackService? = null
            private set
        private var localPlayer: ExoPlayer? = null
        // Accessed only on the player application looper after a local MediaController binds.
        var connectPlayer: Player? = null
            private set

        fun playPreparedQueue(sources: List<MediaSource>, index: Int, positionMs: Long): Boolean {
            val player = localPlayer ?: return false
            QueueStartupProfile.measure("service_apply_timeline", sources.size) {
                player.setMediaSources(sources, index, positionMs)
            }
            player.prepare()
            player.play()
            return true
        }
    }

    private data class NormalQueue(
        val items: List<MediaItem>,
        val index: Int,
        val position: Long,
        val repeat: Int,
        val shuffle: Boolean,
        val shuffleOrder: IntArray?
    )

    private var normalQueue: NormalQueue? = null
    private val transportPreferences by lazy { getSharedPreferences("normal_transport", MODE_PRIVATE) }

    private var memoryRequest = 0L
    private var memoryNotes = emptyMap<String, String>()

    internal fun memoryNote(memoryId: String): String = memoryNotes[memoryId].orEmpty()

    internal suspend fun startMemoryRadio(
        collectionId: String = DEFAULT_MEMORY_RADIO_ID,
        orderedMemoryIds: List<String>? = null,
        shuffle: Boolean = false
    ) {
        val player = checkNotNull(localPlayer)
        val request = ++memoryRequest
        val original = normalQueue
        fun superseded() = destroyed || request != memoryRequest || normalQueue !== original

        val ids = if (shuffle && orderedMemoryIds != null) withContext(Dispatchers.Default) {
            shuffledQueue(orderedMemoryIds).let {
                if (it == orderedMemoryIds && it.size > 1) it.drop(1) + it.first() else it
            }
        } else orderedMemoryIds
        if (superseded()) return
        val moments = MemoryRadioCatalog.get(applicationContext).forPlayback(ids)
        if (superseded()) return
        require(moments.isNotEmpty()) { "No playable saved moments." }
        val sources = memoryRadioSources(applicationContext, collectionId, moments)
        val notes = withContext(Dispatchers.Default) {
            moments.associate { it.segment.memoryId to it.segment.note }
        }

        if (superseded()) return
        check(!restoration.pending) { "The queue changed. Try again." }
        if (original == null) {
            val queue = preserveNormalQueue(player)
            currentCoroutineContext().ensureActive()
            if (superseded()) return
            check(player.currentMediaItemIndex == queue.index && player.repeatMode == queue.repeat &&
                player.shuffleModeEnabled == queue.shuffle) { "The queue changed. Try again." }
            normalQueue = queue
        }

        memoryNotes = notes
        applyingRestore = true
        try {
            player.repeatMode = Player.REPEAT_MODE_OFF
            player.shuffleModeEnabled = false
            QueueStartupProfile.measure("memory_apply_timeline", sources.size) {
                player.setMediaSources(sources)
            }
            player.prepare()
            player.play()
        } catch (failure: RuntimeException) {
            exitMemoryRadio()
            throw failure
        } finally {
            applyingRestore = false
        }
    }

    private suspend fun preserveNormalQueue(player: ExoPlayer): NormalQueue {
        val timeline = player.currentTimeline
        val index = player.currentMediaItemIndex
        val position = player.currentPosition
        val repeat = player.repeatMode
        val shuffle = player.shuffleModeEnabled
        val saved = CompletableDeferred<Boolean>()
        PlaybackPersistence.save(this, PlaybackQueueSnapshot(timeline), index, position) { saved.complete(it) }
        val queue = withContext(Dispatchers.Default) {
            val window = Timeline.Window()
            val items = List(timeline.windowCount) { timeline.getWindow(it, window).mediaItem }
            var next = timeline.getFirstWindowIndex(true)
            val order = if (shuffle && items.size > 1) IntArray(items.size) {
                val current = next
                next = timeline.getNextWindowIndex(current, Player.REPEAT_MODE_OFF, true)
                current
            } else null
            NormalQueue(items, index, position, repeat, shuffle, order)
        }
        check(saved.await()) { "Could not preserve the current queue." }
        return queue
    }

    internal fun exitMemoryRadio() {
        memoryRequest++
        val queue = normalQueue ?: return
        val player = localPlayer ?: return
        applyingRestore = true
        try {
            player.pause()
            if (queue.items.isEmpty()) {
                player.clearMediaItems()
                player.stop()
            } else {
                player.setMediaItems(queue.items, queue.index, queue.position)
            }
            queue.shuffleOrder?.let { player.setShuffleOrder(DefaultShuffleOrder(it, System.nanoTime())) }
            restoreNormalModes(player)
            if (queue.items.isNotEmpty()) player.prepare()
            captureQueue(player)
        } finally {
            applyingRestore = false
        }
        savePosition(player)
    }

    private fun restoreNormalModes(player: Player) {
        val queue = normalQueue ?: return
        normalQueue = null
        memoryNotes = emptyMap()
        player.repeatMode = queue.repeat
        player.shuffleModeEnabled = queue.shuffle
    }

    private var mediaSession: MediaSession? = null
    private var playEventTracker: PlayEventTracker? = null
    private val saveHandler = Handler(Looper.getMainLooper())
    private var destroyed = false
    private val restoration = PlaybackRestoration()
    private var applyingRestore = false
    private var playlistChanged = false
    private var observingLibrary = false
    private var observingStorage = false
    private var storageIndexing = false
    private val restoreRequest = Runnable { retryRestore() }
    private val libraryObserver = object : ContentObserver(saveHandler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            val table = uri?.pathSegments?.getOrNull(1)
            if (table != null && table != "audio" && table != "file") return
            scheduleRestore()
        }
    }
    private val storageReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            storageIndexing = intent.action == Intent.ACTION_MEDIA_MOUNTED
            scheduleRestore()
        }
    }

    // An immutable timeline can cross to the persistence worker without the player.
    private var queueSnapshot: PlaybackQueueSnapshot? = null
    private val checkpointWindow = Timeline.Window()

    private val positionSaver = object : Runnable {
        override fun run() {
            if (restoration.waitingForMusicAccess) retryRestore()
            mediaSession?.player?.let { savePosition(it) }
            saveHandler.postDelayed(this, 5_000L)
        }
    }

    private val persistenceListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val player = (mediaSession?.player as? ForwardingPlayer)?.wrappedPlayer ?: return
            val failedIndex = player.currentMediaItemIndex
            val failedItem = player.currentMediaItem ?: return
            if (BuildConfig.DEBUG) Log.w("RexyPlayback", "Playback failed: ${error.errorCodeName}")
            // Run after Media3 has finished dispatching the error and idle transition.
            saveHandler.post {
                if (destroyed || player.playerError !== error ||
                    player.currentMediaItemIndex != failedIndex || player.currentMediaItem != failedItem
                ) return@post
                val skipFailure = if (failedItem.isMemorySegment) failedIndex < player.mediaItemCount - 1
                    else error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND && player.mediaItemCount > 1
                if (skipFailure) {
                    val nextIndex = player.nextMediaItemIndex
                    if (nextIndex == C.INDEX_UNSET) {
                        // Removing the tail would reset the saved selection to the first track.
                        player.pause()
                        player.seekToPreviousMediaItem()
                    }
                    player.removeMediaItem(failedIndex)
                    if (nextIndex != C.INDEX_UNSET) {
                        player.seekToDefaultPosition(if (nextIndex > failedIndex) nextIndex - 1 else nextIndex)
                        player.prepare()
                    }
                } else {
                    player.pause()
                }
            }
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) memoryRequest++
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                memoryRequest++
                playlistChanged = true
            }
        }

        override fun onEvents(player: Player, events: Player.Events) {
            val changed = playlistChanged ||
                (events.contains(Player.EVENT_TIMELINE_CHANGED) &&
                    player.mediaItemCount != queueSnapshot?.timeline?.windowCount)
            playlistChanged = false
            if (applyingRestore || destroyed) return

            if (player.currentMediaItem?.isMemorySegment == true) {
                if (player.playbackState == Player.STATE_ENDED && player.playWhenReady) player.pause()
                return
            }
            if (normalQueue != null && player.mediaItemCount == 0) {
                exitMemoryRadio()
                return
            }
            if (normalQueue != null) restoreNormalModes(player)
            if (events.contains(Player.EVENT_REPEAT_MODE_CHANGED) || events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) {
                transportPreferences.edit().putInt("repeat", player.repeatMode)
                    .putBoolean("shuffle", player.shuffleModeEnabled).apply()
            }

            // A user's new queue takes precedence over a pending cold restore.
            if (restoration.pending) {
                if (player.mediaItemCount == 0) return
                restoration.supersede()
                stopObservingRestore()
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
        val timeline = player.currentTimeline
        if (queueSnapshot?.timeline !== timeline) queueSnapshot = PlaybackQueueSnapshot(timeline)
    }

    private fun savePosition(player: Player) {
        if (normalQueue != null || player.currentMediaItem?.isMemorySegment == true || restoration.pending || applyingRestore) return
        val queue = queueSnapshot ?: return
        val timeline = queue.timeline
        // Never pair the old queue with a new player's position.
        if (player.mediaItemCount != timeline.windowCount) return
        if (timeline.isEmpty) {
            PlaybackPersistence.save(applicationContext, SavedPlayback.Empty)
            return
        }
        val index = player.currentMediaItemIndex
        if (index !in 0 until timeline.windowCount) return
        val current = player.currentMediaItem ?: return
        val saved = timeline.getWindow(index, checkpointWindow).mediaItem
        if (current.mediaId != saved.mediaId ||
            current.localConfiguration?.uri != saved.localConfiguration?.uri
        ) return
        PlaybackPersistence.save(applicationContext, queue, index, player.currentPosition.coerceAtLeast(0L))
    }

    private fun scheduleRestore() {
        if (destroyed || !restoration.pending) return
        restoration.libraryChanged()
        postRestoreRequest()
    }

    private fun postRestoreRequest() {
        saveHandler.removeCallbacks(restoreRequest)
        saveHandler.postDelayed(restoreRequest, 250L)
    }

    private fun retryRestore() {
        if (destroyed || !restoration.pending) return
        val player = (mediaSession?.player as? ForwardingPlayer)?.wrappedPlayer as? ExoPlayer ?: return
        if (!restoration.start(hasMusicReadPermission())) return
        if (!observingLibrary) {
            try {
                val mediaRoot = "content://${MediaStore.AUTHORITY}".toUri()
                contentResolver.registerContentObserver(mediaRoot, true, libraryObserver)
                observingLibrary = true
            } catch (_: SecurityException) {
                // Permission can change between the check and registration.
            }
        }
        PlaybackPersistence.load(applicationContext, storageIndexing) { result ->
            saveHandler.post {
                if (destroyed) return@post
                if (restoration.complete(result.waitingForMusicAccess, result.waitingForStorage)) {
                    stopObservingRestore()
                    restoreQueue(player, result.snapshot)
                } else if (restoration.needsLibraryRetry) {
                    postRestoreRequest()
                }
            }
        }
    }

    private fun stopObservingRestore() {
        saveHandler.removeCallbacks(restoreRequest)
        if (observingLibrary) {
            contentResolver.unregisterContentObserver(libraryObserver)
            observingLibrary = false
        }
        if (observingStorage) {
            unregisterReceiver(storageReceiver)
            observingStorage = false
        }
    }

    private fun restoreQueue(player: ExoPlayer, saved: SavedPlayback?) {
        if (player.mediaItemCount > 0) {
            captureQueue(player)
            savePosition(player)
            return
        }
        // A read failure is not an empty queue: don't erase existing storage.
        if (saved == null) return
        if (saved.queue.isEmpty()) {
            queueSnapshot = PlaybackQueueSnapshot(Timeline.EMPTY)
            return
        }

        applyingRestore = true
        try {
            val queueId = UUID.randomUUID()
            val items = saved.queue.map { entry ->
                val listening = saved.listeningSongs[entry.queueIndex]
                MediaItem.Builder()
                    .setMediaId(entry.mediaId)
                    .setUri(Uri.parse(entry.uri))
                    .setTag(Bundle().apply {
                        putString(PLAYBACK_QUEUE_ENTRY_ID, "$queueId:${entry.queueIndex}")
                        entry.songKey?.let { putString(PLAYBACK_SONG_KEY, it) }
                        entry.mediaVolume?.let { putString(PLAYBACK_MEDIA_VOLUME, it) }
                        listening?.let { putListeningSong(it) }
                        if (entry.queueIndex == saved.currentIndex) putListeningStart(ListeningStart.RESUMED)
                    })
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(entry.title)
                            .setArtist(entry.artist)
                            .setAlbumTitle(listening?.album)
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
        savePosition(player)
    }

    private var lastRecordedSong: Pair<Uri, String?>? = null
    private val historyListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (!player.isPlaying) return
            val item = player.currentMediaItem ?: return
            if (item.isMemorySegment) return
            val id = item.mediaId.toLongOrNull() ?: return
            val uri = item.localConfiguration?.uri ?: return
            val key = item.playbackExtras?.getString(PLAYBACK_SONG_KEY)
            val identity = uri to key
            if (identity == lastRecordedSong) return
            lastRecordedSong = identity

            val song = LocalSong(
                id = id,
                title = item.mediaMetadata.title?.toString()
                    ?.takeIf { it.isNotBlank() } ?: "Unknown title",
                artist = item.mediaMetadata.artist?.toString()
                    ?.takeIf { it.isNotBlank() } ?: "Unknown artist",
                durationMs = item.playbackExtras?.getLong(LISTENING_DURATION_MS)?.takeIf { it > 0L }
                    ?: player.duration.coerceAtLeast(0L),
                uri = uri,
                album = item.mediaMetadata.albumTitle?.toString() ?: "Unknown album",
                persistentKey = key
            )
            // MusicCollections already queues the write on a background worker.
            ListeningHistoryStore.record(applicationContext, song)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val player = createPlaybackPlayer(this)

        instance = this
        player.repeatMode = transportPreferences.getInt("repeat", Player.REPEAT_MODE_OFF)
        player.shuffleModeEnabled = transportPreferences.getBoolean("shuffle", false)
        if (BuildConfig.DEBUG) player.addAnalyticsListener(EventLogger())
        // Keep the CPU available during active screen-off playback.
        player.setWakeMode(C.WAKE_MODE_LOCAL)
        RexyPlaybackGain.attach(player)
        RexyManualFade.attach(player)
        RexySleepTimer.attach(player)
        player.addListener(historyListener)
        PlayEventStore.recover(applicationContext)
        val tracker = PlayEventTracker(applicationContext, player)
        playEventTracker = tracker
        player.addListener(tracker)
        player.addListener(persistenceListener)
        mediaSession = MediaSession.Builder(this, ListeningCommandPlayer(player, tracker) { memoryRequest++ })
            .setCallback(PlaybackSessionCallback)
            .build()
        localPlayer = player
        connectPlayer = mediaSession?.player

        ContextCompat.registerReceiver(this, storageReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_SCANNER_FINISHED)
            addDataScheme("file")
        }, ContextCompat.RECEIVER_EXPORTED)
        observingStorage = true
        retryRestore()
        saveHandler.postDelayed(positionSaver, 5_000L)
    }

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo
    ): MediaSession? = mediaSession?.takeIf {
        // Media buttons and legacy browsers use placeholders here. onConnectAsync checks real clients.
        controllerInfo.isTrusted || controllerInfo.uid < 0
    }

    override fun onDestroy() {
        destroyed = true
        if (instance === this) instance = null
        stopObservingRestore()
        saveHandler.removeCallbacksAndMessages(null)
        mediaSession?.run {
            // Don't overwrite the previous queue if the async restore never finished.
            if (player.mediaItemCount > 0 || (!restoration.pending && queueSnapshot != null)) {
                restoration.supersede()
                captureQueue(player)
                savePosition(player)
            }
            val playback = (player as ForwardingPlayer).wrappedPlayer as ExoPlayer
            if (localPlayer === playback) {
                localPlayer = null
                connectPlayer = null
            }
            RexyManualFade.detach(playback)
            RexySleepTimer.detach(playback)
            RexyPlaybackGain.detach(playback)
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

@androidx.annotation.OptIn(UnstableApi::class)
internal fun createPlaybackPlayer(context: android.content.Context): ExoPlayer =
        ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
