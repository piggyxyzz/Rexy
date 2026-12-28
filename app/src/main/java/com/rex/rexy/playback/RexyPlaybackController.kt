package com.rex.rexy.playback

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.os.Bundle
import android.net.Uri
import android.widget.Toast
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.ListeningSong
import com.rex.rexy.data.local.ListeningStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val LARGE_QUEUE_SIZE = 1_000
private const val COLLECTION_ID = "com.rex.rexy.collectionId"
internal const val PLAYBACK_QUEUE_ENTRY_ID = "rexy.playback.queueEntryId"

internal fun <T> shuffledQueue(entries: List<T>, random: kotlin.random.Random = kotlin.random.Random.Default) =
    entries.shuffled(random)

@androidx.annotation.OptIn(UnstableApi::class)
class RexyPlaybackController internal constructor(
    context: Context,
    private val resolveToken: () -> SessionToken,
    private val usesLocalService: Boolean = false
) {
    constructor(context: Context) : this(context, {
        val app = context.applicationContext
        SessionToken(app, ComponentName(app, RexyPlaybackService::class.java))
    }, usesLocalService = true)

    private val appContext = context.applicationContext

    private var controller: MediaController? = null
    private var released = false
    private var pendingPlaybackRequest: (() -> Unit)? = null
    private var queuePreparation: Job? = null

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate
    )

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var progressJob: Job? = null
    private var uiVisible = false
    private var detailedProgress = false

    private var queueSnapshot: List<QueueTrack> = emptyList()
    private var queueTimeline: Timeline? = null
    private var queueProjection: Job? = null

    private fun refreshQueue(player: Player) {
        val timeline = player.currentTimeline
        if (queueTimeline === timeline) return
        queueTimeline = timeline
        queueProjection?.cancel()
        queueProjection = null

        if (timeline.windowCount < LARGE_QUEUE_SIZE) {
            queueSnapshot = buildQueueSnapshot(timeline)
            return
        }
        // Publish the new queue and its selected index together.
        queueProjection = scope.launch {
            val snapshot = withContext(Dispatchers.Default) {
                buildQueueSnapshot(timeline) { ensureActive() }
            }
            queueProjection = null
            queueSnapshot = snapshot
            updateState()
        }
    }

    private fun buildQueueSnapshot(timeline: Timeline, checkActive: () -> Unit = {}): List<QueueTrack> =
        QueueStartupProfile.measure("ui_snapshot", timeline.windowCount) {
            val window = Timeline.Window()
            List(timeline.windowCount) { index ->
                checkActive()
                val item = timeline.getWindow(index, window).mediaItem
                val title = item.mediaMetadata.title
                    ?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Unknown title"

                val artist = item.mediaMetadata.artist
                    ?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Unknown artist"

                val artworkSong = item.playbackUri()?.let { uri ->
                    LocalSong(
                        id = item.sourceSongId ?: 0L,
                        title = title,
                        artist = artist,
                        durationMs = item.mediaMetadata.extras?.getLong(LISTENING_DURATION_MS) ?: 0L,
                        uri = uri,
                        album = item.mediaMetadata.albumTitle?.toString() ?: "Unknown album",
                        persistentKey = item.mediaMetadata.extras?.getString(PLAYBACK_SONG_KEY)
                    )
                }

                QueueTrack(
                    index = index,
                    title = title,
                    artist = artist,
                    song = artworkSong,
                    entryId = item.queueEntryId
                )
            }
        }

    private val playerListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (uiVisible) {
                Toast.makeText(appContext, when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND -> "This audio file is unavailable."
                    PlaybackException.ERROR_CODE_IO_NO_PERMISSION -> "Rexy can’t access this audio file."
                    else -> "Couldn’t play this audio file."
                }, Toast.LENGTH_SHORT).show()
            }
        }

        override fun onEvents(
            player: Player,
            events: Player.Events
        ) {
            // The volume control observes the fade directly; avoid rebuilding the entire UI state per gain step.
            if (events.size() == 1 && events.contains(Player.EVENT_VOLUME_CHANGED)) return
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                refreshQueue(player)
            }

            updateState()
        }
    }

    private var disconnect: (() -> Unit)? = null
    private var reconnectJob: Job? = null
    private var retryDelayMs = 250L

    init {
        scheduleConnection(0L)
    }

    private fun scheduleConnection(delayMs: Long = retryDelayMs) {
        if (released) return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(delayMs)
            try {
                val token = withContext(Dispatchers.IO) { resolveToken() }
                connect(token)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                connectionFailed(e)
            }
        }
    }

    private fun connectionFailed(error: Exception? = null) {
        if (released) return
        if (error != null) Log.w("RexyPlayback", "MediaController connection failed", error)
        controller?.removeListener(playerListener)
        controller = null
        queuePreparation?.cancel()
        queueProjection?.cancel()
        queueProjection = null
        queueTimeline = null
        val release = disconnect
        disconnect = null
        release?.invoke()
        _state.value = _state.value.copy(isPlaying = false, hasPrevious = false, hasNext = false)
        syncProgressPolling()
        scheduleConnection()
        retryDelayMs = (retryDelayMs * 2).coerceAtMost(8_000L)
    }

    private fun connect(token: SessionToken) {
        val controllerFuture = MediaController.Builder(appContext, token)
            .setListener(object : MediaController.Listener {
                override fun onDisconnected(disconnected: MediaController) {
                    if (controller === disconnected) connectionFailed()
                }
            })
            .buildAsync()
        val release = { MediaController.releaseFuture(controllerFuture) }
        disconnect = release
        controllerFuture.addListener(
            {
                if (!released && disconnect === release) {
                    val connected = try {
                        controllerFuture.get().also { check(it.isConnected) }
                    } catch (e: Exception) {
                        connectionFailed(e)
                        return@addListener
                    }
                    controller = connected
                    retryDelayMs = 250L
                    connected.addListener(playerListener)
                    refreshQueue(connected)
                    updateState()

                    val request = pendingPlaybackRequest
                    pendingPlaybackRequest = null
                    request?.invoke()
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private fun updateState() {
        if (queueProjection != null) return
        val player = controller ?: return

        val item = player.currentMediaItem
        val id = item?.sourceSongId

        val segment = item?.memorySegment()
        val duration = player.duration.takeIf { it > 0L } ?: segment?.durationMs ?: 0L

        val song = if (item != null && id != null) {
            LocalSong(
                id = id,
                title = item.mediaMetadata.title
                    ?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Unknown title",
                artist = item.mediaMetadata.artist
                    ?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Unknown artist",
                durationMs = item.mediaMetadata.extras?.getLong(LISTENING_DURATION_MS)?.takeIf { it > 0L } ?: duration,
                album = item.mediaMetadata.albumTitle?.toString() ?: "Unknown album",
                persistentKey = item.mediaMetadata.extras?.getString(PLAYBACK_SONG_KEY),
                uri = item.playbackUri()
                    ?: ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
            )
        } else {
            null
        }

        _state.value = PlaybackUiState(
            song = song,
            isPlaying = player.isPlaying ||
                    (player.playWhenReady &&
                            player.playbackState == Player.STATE_BUFFERING),
            positionMs = if (song != null) {
                player.currentPosition.coerceAtLeast(0L)
            } else {
                0L
            },
            durationMs = duration,
            hasPrevious = player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
            ) && player.hasPreviousMediaItem(),
            hasNext = player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            ) && player.hasNextMediaItem(),
            queue = queueSnapshot,
            currentIndex = player.currentMediaItemIndex,
            memorySegment = segment?.let {
                if (usesLocalService) it.copy(note = RexyPlaybackService.instance?.memoryNote(it.memoryId).orEmpty())
                else it
            },
            currentQueueEntryId = item?.queueEntryId,
            collectionId = item?.mediaMetadata?.extras?.getString(COLLECTION_ID)
                ?.takeUnless { player.playbackState == Player.STATE_ENDED }
        )
        syncProgressPolling()
    }


    /** Called on the main thread when the activity enters or leaves the screen. */
    fun setUiVisible(visible: Boolean) {
        if (released || uiVisible == visible) return
        uiVisible = visible

        if (visible) {
            updateState()
        } else {
            syncProgressPolling()
        }
    }

    /** Called on the main thread as the shared player expands or collapses. */
    fun setDetailedProgressPolling(enabled: Boolean) {
        if (released || detailedProgress == enabled) return
        detailedProgress = enabled

        // Cancel the previous delay so the new cadence takes effect immediately.
        progressJob?.cancel()
        progressJob = null

        if (uiVisible) updateState()
    }

    private fun syncProgressPolling() {
        val player = controller

        // Periodic UI polling is unnecessary when hidden or not playing.
        if (!uiVisible || player?.isPlaying != true) {
            progressJob?.cancel()
            progressJob = null
            return
        }

        // Do not create duplicate polling coroutines.
        if (progressJob?.isActive == true) return

        progressJob = scope.launch {
            while (isActive) {
                val activePlayer = controller ?: break

                val current = _state.value

                val position = if (current.song != null) {
                    activePlayer.currentPosition.coerceAtLeast(0L)
                } else {
                    0L
                }

                if (queueProjection == null && current.positionMs != position) {
                    _state.value = current.copy(
                        positionMs = position
                    )
                }

                delay(if (detailedProgress) 300L else 1_000L)
            }
        }
    }

    fun playOrPause(song: LocalSong, queue: List<LocalSong>) =
        playCollectionTrack(null, song, queue)

    fun playCollectionTrack(id: String?, song: LocalSong, queue: List<LocalSong>) {
        cancelQueuePreparation()
        val player = controller ?: run {
            pendingPlaybackRequest = { playCollectionTrack(id, song, queue) }
            return
        }

        // Tapping the current song still toggles playback.
        if (player.currentMediaItem?.isMemorySegment != true && player.currentMediaItem?.matches(song) == true) {
            togglePlayback()
            return
        }

        val index = queue.indexOfFirst { it.uri == song.uri }
        if (index >= 0) playCollectionAt(queue, 0L, id, index, ListeningStart.MANUAL_SELECTION)
        else playCollectionAt(listOf(song), 0L, id, start = ListeningStart.MANUAL_SELECTION)
    }

    fun playCollection(songs: List<LocalSong>) = playCollectionAt(songs, 0L)

    fun toggleCollection(id: String, songs: List<LocalSong>) {
        if (_state.value.collectionId == id) togglePlayback()
        else playCollectionAt(songs, 0L, id)
    }

    fun shuffleCollection(id: String, songs: List<LocalSong>) =
        playCollectionAt(songs, 0L, id, shuffle = true)

    fun reliveMoment(song: LocalSong, savedPositionMs: Long) {
        cancelQueuePreparation()
        val start = momentStartPosition(savedPositionMs, song.durationMs)
        val player = controller ?: run {
            pendingPlaybackRequest = { reliveMoment(song, savedPositionMs) }
            return
        }
        val index = (0 until player.mediaItemCount).firstOrNull {
            player.getMediaItemAt(it).let { item -> !item.isMemorySegment && item.matches(song) }
        }
        if (index != null && player.isCommandAvailable(Player.COMMAND_SEEK_TO_MEDIA_ITEM)) {
            player.seekTo(index, start)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
            updateState()
        } else {
            playCollectionAt(listOf(song), start, start = ListeningStart.MANUAL_SELECTION)
        }
    }

    private fun cancelQueuePreparation() {
        pendingPlaybackRequest = null
        queuePreparation?.cancel()
        queuePreparation = null
    }

    private fun playCollectionAt(
        songs: List<LocalSong>,
        positionMs: Long,
        id: String? = null,
        startIndex: Int = 0,
        start: ListeningStart = ListeningStart.QUEUE_START,
        shuffle: Boolean = false
    ) {
        if (songs.isEmpty()) return
        cancelQueuePreparation()

        val player = controller ?: run {
            pendingPlaybackRequest = { playCollectionAt(songs, positionMs, id, startIndex, start, shuffle) }
            return
        }

        fun prepareItems(checkActive: () -> Unit = {}) =
            QueueStartupProfile.measure("media_item_creation", songs.size) {
                buildPlaybackItems(if (shuffle) shuffledQueue(songs) else songs, id, startIndex, start, checkActive)
            }

        fun submit(items: List<MediaItem>) {
            QueueStartupProfile.measure("controller_set_timeline", items.size) {
                player.setMediaItems(items, startIndex, positionMs)
            }
            QueueStartupProfile.measure("controller_prepare_and_play", items.size) {
                player.prepare()
                player.play()
            }
            updateState()
        }

        if (songs.size < LARGE_QUEUE_SIZE) {
            submit(prepareItems())
        } else {
            val canPlayLocally = usesLocalService &&
                player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS) &&
                player.isCommandAvailable(Player.COMMAND_PREPARE) &&
                player.isCommandAvailable(Player.COMMAND_PLAY_PAUSE)
            queuePreparation = scope.launch {
                val (items, sources) = withContext(Dispatchers.Default) {
                    val items = prepareItems { ensureActive() }
                    val sources = if (canPlayLocally) {
                        QueueStartupProfile.measure("media_source_creation", items.size) {
                            val factory = DefaultMediaSourceFactory(appContext)
                            items.map { item ->
                                ensureActive()
                                factory.createMediaSource(item)
                            }
                        }
                    } else null
                    items to sources
                }
                queuePreparation = null
                if (controller !== player) return@launch
                if (sources == null || !RexyPlaybackService.playPreparedQueue(sources, startIndex, positionMs)) {
                    submit(items)
                }
            }
        }
    }

    fun startPlaybackFadeHold(): Long? {
        val player = controller ?: return null
        if (player.currentMediaItem == null) return null
        return RexyManualFade.startHold()
    }

    fun releasePlaybackFadeHold(id: Long) = RexyManualFade.releaseHold(id)

    fun startMemoryRadio() = startMemoryRadio(DEFAULT_MEMORY_RADIO_ID, null)

    internal fun toggleMemoryCollection(collectionId: String, orderedMemoryIds: List<String>, shuffle: Boolean = false) {
        if (controller?.currentMediaItem?.mediaMetadata?.extras?.getString(COLLECTION_ID) == collectionId &&
            controller?.playbackState != Player.STATE_ENDED
        ) togglePlayback()
        else startMemoryRadio(collectionId, orderedMemoryIds, shuffle)
    }

    private fun startMemoryRadio(collectionId: String, orderedMemoryIds: List<String>?, shuffle: Boolean = false) {
        cancelQueuePreparation()
        if (!usesLocalService) return
        val service = RexyPlaybackService.instance ?: run {
            pendingPlaybackRequest = { startMemoryRadio(collectionId, orderedMemoryIds, shuffle) }
            return
        }
        queuePreparation = scope.launch {
            try {
                val ids = if (shuffle && orderedMemoryIds != null) withContext(Dispatchers.Default) {
                    shuffledQueue(orderedMemoryIds).let {
                        if (it == orderedMemoryIds && it.size > 1) it.drop(1) + it.first() else it
                    }
                } else orderedMemoryIds
                service.startMemoryRadio(collectionId, ids)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                Log.w("RexyPlayback", "Memory Radio unavailable", failure)
                Toast.makeText(appContext, if (failure is IllegalArgumentException) "No playable saved moments."
                    else "Could not start Memory Radio. Try again.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun exitMemoryRadio() {
        cancelQueuePreparation()
        RexyPlaybackService.instance?.exitMemoryRadio()
    }

    fun togglePlaybackWithFade() {
        cancelQueuePreparation()
        val player = controller ?: return
        if (player.currentMediaItem == null) return
        // The service and UI share a process, just as for Rexy's sleep timer.
        RexyManualFade.toggle()
    }

    fun togglePlayback() {
        cancelQueuePreparation()
        val player = transportPlayer() ?: return
        if (RexyManualFade.interceptToggle()) return

        if (player.playerError != null) {
            player.prepare()
            player.play()
        } else if (player.playWhenReady) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
            }

            player.play()
        }

        updateState()
    }

    /** Reads the exact position on the main thread for lyric and memory actions. */
    fun lyricPosition(song: LocalSong): Long? {
        val player = transportPlayer() ?: return null
        val item = player.currentMediaItem ?: return null
        if (!item.matches(song) || player.duration <= 0L) return null
        val relative = player.currentPosition.coerceIn(0L, player.duration)
        return item.memorySegment()?.songPosition(relative) ?: relative
    }

    fun seekTo(positionMs: Long, expectedMemoryId: String?) {
        if (transportPlayer()?.currentMediaItem?.memorySegment()?.memoryId == expectedMemoryId) seekTo(positionMs)
    }

    fun seekTo(positionMs: Long) {
        val player = transportPlayer() ?: return

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM
            )
        ) return

        val duration = player.duration.takeIf { it > 0L }
            ?: player.currentMediaItem?.memorySegment()?.durationMs ?: return

        player.seekTo(positionMs.coerceIn(0L, duration))
        updateState()
    }

    // A second tap may arrive before MediaController receives the new item's command set.
    private fun transportPlayer(): Player? {
        val session = if (usesLocalService && controller != null) RexyPlaybackService.connectPlayer else null
        return session?.takeIf { it.currentMediaItem?.isMemorySegment == true } ?: controller
    }

    fun skipPrevious(): Int? {
        val player = transportPlayer() ?: return null

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
            ) || !player.hasPreviousMediaItem()
        ) return null

        cancelQueuePreparation()
        val previousIndex = player.currentMediaItemIndex
        player.seekToPreviousMediaItem()
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        updateState()
        return player.currentMediaItemIndex.takeIf { it != previousIndex }
    }

    fun skipNext(): Int? {
        val player = transportPlayer() ?: return null

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            ) || !player.hasNextMediaItem()
        ) return null

        cancelQueuePreparation()
        val previousIndex = player.currentMediaItemIndex
        player.seekToNextMediaItem()
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        updateState()
        return player.currentMediaItemIndex.takeIf { it != previousIndex }
    }

    fun moveQueueTrack(fromIndex: Int, toIndex: Int): Boolean {
        val player = controller ?: return false

        if (!player.isCommandAvailable(
                Player.COMMAND_CHANGE_MEDIA_ITEMS
            )
        ) return false

        if (fromIndex !in 0 until player.mediaItemCount ||
            toIndex !in 0 until player.mediaItemCount
        ) return false

        if (fromIndex == toIndex) return false

        if (!queueItemIsCurrent(player, fromIndex) || !queueItemIsCurrent(player, toIndex)) return false
        player.moveMediaItem(fromIndex, toIndex)

        refreshQueue(player)
        updateState()

        return true
    }
    fun playFromQueue(index: Int): Boolean {
        val player = transportPlayer() ?: return false

        if (index !in 0 until player.mediaItemCount ||
            (index == player.currentMediaItemIndex && player.playerError == null)) return false

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_MEDIA_ITEM
            )
        ) return false

        if (!queueItemIsCurrent(player, index)) return false
        cancelQueuePreparation()
        if (index != player.currentMediaItemIndex) player.seekToDefaultPosition(index)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.play()

        updateState()
        return player.currentMediaItemIndex == index
    }

    private fun queueItemIsCurrent(player: Player, index: Int): Boolean {
        if (queueProjection == null) return true
        // Source updates can rebuild the projection without moving the visible tracks.
        val visibleTrack = queueSnapshot.getOrNull(index) ?: return false
        val item = player.getMediaItemAt(index)
        visibleTrack.entryId?.let { return it == item.queueEntryId }
        val visibleSong = visibleTrack.song ?: return false
        return item.mediaId == visibleSong.id.toString() && item.matches(visibleSong)
    }

    fun release() {
        released = true
        pendingPlaybackRequest = null

        scope.cancel()

        controller?.removeListener(playerListener)
        controller = null

        // Disconnect the UI, not the service's ExoPlayer.
        disconnect?.invoke()
        disconnect = null
    }
}

internal fun momentStartPosition(savedPositionMs: Long, durationMs: Long): Long =
    (savedPositionMs.coerceAtLeast(0L) - 5_000L).coerceAtLeast(0L)
        .coerceAtMost(durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)

private fun MediaItem.playbackUri(): Uri? = localConfiguration?.uri
    ?: mediaMetadata.extras?.getString(PLAYBACK_SONG_URI)?.let(Uri::parse)

private val MediaItem.queueEntryId: String?
    get() = mediaMetadata.extras?.getString(PLAYBACK_QUEUE_ENTRY_ID)

private fun MediaItem.matches(song: LocalSong): Boolean =
    playbackUri() == song.uri && mediaMetadata.extras?.getString(PLAYBACK_SONG_KEY) == song.stableKey

internal fun buildPlaybackItems(
    songs: List<LocalSong>,
    id: String?,
    startIndex: Int,
    start: ListeningStart,
    checkActive: () -> Unit = {}
): List<MediaItem> {
    val queueId = UUID.randomUUID()
    return songs.mapIndexed { index, track ->
        checkActive()
        val extras = Bundle().apply {
            id?.let { putString(COLLECTION_ID, it) }
            putString(PLAYBACK_QUEUE_ENTRY_ID, "$queueId:$index")
            putString(PLAYBACK_SONG_KEY, track.stableKey)
            putString(PLAYBACK_SONG_URI, track.uri.toString())
            track.mediaVolume?.let { putString(PLAYBACK_MEDIA_VOLUME, it) }
            putListeningSong(ListeningSong(track))
            if (index == startIndex) putListeningStart(start)
        }
        MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(track.uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }
}
