package com.rex.rexy.playback

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val COLLECTION_ID = "com.rex.rexy.collectionId"

class RexyPlaybackController(context: Context) {

    private val appContext = context.applicationContext

    private var controller: MediaController? = null
    private var released = false
    private var pendingPlaybackRequest: (() -> Unit)? = null

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate
    )

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var progressJob: Job? = null
    private var uiVisible = false
    private var detailedProgress = false

    private var queueSnapshot: List<QueueTrack> = emptyList()

    private fun refreshQueue(player: Player) {
        queueSnapshot = (0 until player.mediaItemCount).map { index ->
            val item = player.getMediaItemAt(index)

            val title = item.mediaMetadata.title
                ?.toString()
                ?.takeIf { it.isNotBlank() }
                ?: "Unknown title"

            val artist = item.mediaMetadata.artist
                ?.toString()
                ?.takeIf { it.isNotBlank() }
                ?: "Unknown artist"

            val artworkSong = item.localConfiguration?.uri?.let { uri ->
                LocalSong(
                    id = item.mediaId.toLongOrNull() ?: 0L,
                    title = title,
                    artist = artist,
                    durationMs = 0L,
                    uri = uri
                )
            }

            QueueTrack(
                index = index,
                title = title,
                artist = artist,
                song = artworkSong
            )
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(
            player: Player,
            events: Player.Events
        ) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                refreshQueue(player)
            }

            updateState()
        }
    }

    private var disconnect: (() -> Unit)? = null

    init {
        scope.launch {
            // SessionToken resolves the service through PackageManager.
            val token = withContext(Dispatchers.IO) {
                SessionToken(appContext, ComponentName(appContext, RexyPlaybackService::class.java))
            }
            connect(token)
        }
    }

    private fun connect(token: SessionToken) {
        val controllerFuture = MediaController.Builder(appContext, token).buildAsync()
        disconnect = { MediaController.releaseFuture(controllerFuture) }
        controllerFuture.addListener(
            {
                if (!released) {
                    try {
                        val connected = controllerFuture.get()

                        controller = connected
                        connected.addListener(playerListener)

                        refreshQueue(connected)
                        updateState()

                        val request = pendingPlaybackRequest
                        pendingPlaybackRequest = null
                        request?.invoke()
                    } catch (e: Exception) {
                        Log.e(
                            "RexyPlayback",
                            "MediaController connection failed",
                            e
                        )
                    }
                }
            },
            ContextCompat.getMainExecutor(appContext)
        )
    }

    private fun updateState() {
        val player = controller ?: return

        val item = player.currentMediaItem
        val id = item?.mediaId?.toLongOrNull()

        val duration = player.duration
            .takeIf { it > 0L } ?: 0L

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
                durationMs = duration,
                uri = item.localConfiguration?.uri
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

                if (current.positionMs != position) {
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
        val player = controller ?: run {
            pendingPlaybackRequest = { playCollectionTrack(id, song, queue) }
            return
        }

        // Tapping the current song still toggles playback.
        if (player.currentMediaItem?.mediaId == song.id.toString()) {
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
        playCollectionAt(songs.shuffled(), 0L, id)

    fun reliveMoment(song: LocalSong, savedPositionMs: Long) {
        val start = momentStartPosition(savedPositionMs, song.durationMs)
        val player = controller ?: run {
            pendingPlaybackRequest = { reliveMoment(song, savedPositionMs) }
            return
        }
        val index = (0 until player.mediaItemCount).firstOrNull {
            player.getMediaItemAt(it).localConfiguration?.uri == song.uri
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

    private fun playCollectionAt(
        songs: List<LocalSong>,
        positionMs: Long,
        id: String? = null,
        startIndex: Int = 0,
        start: ListeningStart = ListeningStart.QUEUE_START
    ) {
        if (songs.isEmpty()) return

        val player = controller ?: run {
            pendingPlaybackRequest = { playCollectionAt(songs, positionMs, id, startIndex, start) }
            return
        }

        val mediaItems = songs.mapIndexed { index, track ->
            val extras = Bundle().apply {
                id?.let { putString(COLLECTION_ID, it) }
                track.persistentKey?.let { putString(PLAYBACK_SONG_KEY, track.stableKey) }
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

        player.setMediaItems(mediaItems, startIndex, positionMs)
        refreshQueue(player)
        player.prepare()
        player.play()
        updateState()
    }

    fun togglePlayback() {
        val player = controller ?: return

        if (player.playWhenReady) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) {
                player.seekTo(0L)
            }

            player.play()
        }

        updateState()
    }

    /** Called on the main thread at the exact moment a lyric is marked. */
    fun lyricPosition(song: LocalSong): Long? {
        val player = controller ?: return null
        val item = player.currentMediaItem ?: return null
        if (item.mediaId != song.id.toString() || _state.value.song?.uri != song.uri || player.duration <= 0L) return null
        return player.currentPosition.coerceIn(0L, player.duration)
    }

    fun seekTo(positionMs: Long) {
        val player = controller ?: return

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM
            )
        ) return

        val duration = player.duration
            .takeIf { it > 0L } ?: return

        player.seekTo(positionMs.coerceIn(0L, duration))
        updateState()
    }

    fun skipPrevious(): Int? {
        val player = controller ?: return null

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
            ) || !player.hasPreviousMediaItem()
        ) return null

        val previousIndex = player.currentMediaItemIndex
        player.seekToPreviousMediaItem()
        updateState()
        return player.currentMediaItemIndex.takeIf { it != previousIndex }
    }

    fun skipNext(): Int? {
        val player = controller ?: return null

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            ) || !player.hasNextMediaItem()
        ) return null

        val previousIndex = player.currentMediaItemIndex
        player.seekToNextMediaItem()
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

        player.moveMediaItem(fromIndex, toIndex)

        refreshQueue(player)
        updateState()

        return true
    }
    fun playFromQueue(index: Int): Boolean {
        val player = controller ?: return false

        if (index !in 0 until player.mediaItemCount || index == player.currentMediaItemIndex) return false

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_MEDIA_ITEM
            )
        ) return false

        player.seekToDefaultPosition(index)
        player.play()

        updateState()
        return player.currentMediaItemIndex == index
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
