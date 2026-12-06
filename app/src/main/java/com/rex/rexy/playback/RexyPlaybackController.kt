
package com.rex.rexy.playback

import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.rex.rexy.data.local.LocalSong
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

class RexyPlaybackController(context: Context) {

    private val appContext = context.applicationContext

    private var controller: MediaController? = null
    private var released = false
    private var pendingSelection:
            Pair<LocalSong, List<LocalSong>>? = null

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate
    )

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    // Only exists while playback progress needs updating.
    private var progressJob: Job? = null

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

    private val controllerFuture = MediaController.Builder(
        appContext,
        SessionToken(
            appContext,
            ComponentName(
                appContext,
                RexyPlaybackService::class.java
            )
        )
    ).buildAsync()

    init {
        // The MediaController connects asynchronously.
        controllerFuture.addListener(
            {
                if (!released) {
                    try {
                        val connected = controllerFuture.get()

                        controller = connected
                        connected.addListener(playerListener)

                        refreshQueue(connected)
                        updateState()

                        // Honor a song tap made during connection.
                        pendingSelection?.let { (song, queue) ->
                            pendingSelection = null
                            playOrPause(song, queue)
                        }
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
            currentIndex = player.currentMediaItemIndex
        )
        syncProgressPolling()
    }


    private fun syncProgressPolling() {
        val player = controller

        // Stop the progress job whenever playback is inactive.
        if (player?.isPlaying != true) {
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

                // Update only the position in the existing state.
                // Keep the current song and queue information intact.
                if (current.positionMs != position) {
                    _state.value = current.copy(
                        positionMs = position
                    )
                }

                delay(300L)
            }
        }
    }

    fun playOrPause(
        song: LocalSong,
        queue: List<LocalSong>
    ) {
        val player = controller ?: run {
            pendingSelection = song to queue
            return
        }

        // Tapping the current song still toggles playback.
        if (player.currentMediaItem?.mediaId == song.id.toString()) {
            togglePlayback()
            return
        }

        // Guarantee that the selected song is in the playlist.
        val orderedSongs = if (queue.any { it.uri == song.uri }) {
            queue
        } else {
            listOf(song)
        }

        val startIndex = orderedSongs.indexOfFirst {
            it.uri == song.uri
        }

        val mediaItems = orderedSongs.map { track ->
            MediaItem.Builder()
                .setMediaId(track.id.toString())
                .setUri(track.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setMediaType(
                            MediaMetadata.MEDIA_TYPE_MUSIC
                        )
                        .build()
                )
                .build()
        }

        // Load the entire queue, starting with the tapped song.
        player.setMediaItems(
            mediaItems,
            startIndex,
            0L
        )

        refreshQueue(player)
        player.prepare()
        player.play()

        updateState()
    }

    fun playCollection(songs: List<LocalSong>) {
        if (songs.isEmpty()) return

        val player = controller ?: run {
            pendingSelection = songs.first() to songs
            return
        }

        val mediaItems = songs.map { track ->
            MediaItem.Builder()
                .setMediaId(track.id.toString())
                .setUri(track.uri)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(track.title)
                        .setArtist(track.artist)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                        .build()
                )
                .build()
        }

        player.setMediaItems(mediaItems, 0, 0L)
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

    fun skipPrevious() {
        val player = controller ?: return

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM
            ) || !player.hasPreviousMediaItem()
        ) return

        player.seekToPreviousMediaItem()
        updateState()
    }

    fun skipNext() {
        val player = controller ?: return

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
            ) || !player.hasNextMediaItem()
        ) return

        player.seekToNextMediaItem()
        updateState()
    }

    fun moveQueueTrack(fromIndex: Int, toIndex: Int): Boolean {
        val player = controller ?: return false

        if (!player.isCommandAvailable(
                Player.COMMAND_CHANGE_MEDIA_ITEMS
            )
        ) return false

        val currentIndex = player.currentMediaItemIndex

        // Only rearrange upcoming songs.
        if (fromIndex <= currentIndex ||
            toIndex <= currentIndex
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
    fun playFromQueue(index: Int) {
        val player = controller ?: return

        if (index !in 0 until player.mediaItemCount) return
        if (index == player.currentMediaItemIndex) return

        if (!player.isCommandAvailable(
                Player.COMMAND_SEEK_TO_MEDIA_ITEM
            )
        ) return

        player.seekToDefaultPosition(index)
        player.play()

        updateState()
    }

    fun release() {
        released = true
        pendingSelection = null

        scope.cancel()

        controller?.removeListener(playerListener)
        controller = null

        // Disconnect the UI, not the service's ExoPlayer.
        MediaController.releaseFuture(controllerFuture)
    }
}
