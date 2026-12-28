package com.rex.rexy.connect

import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.playback.MemorySegment
import com.rex.rexy.playback.memorySegment
import com.rex.rexy.playback.isMemorySegment
import com.rex.rexy.playback.sourceSongId
import com.rex.rexy.playback.RexyPlaybackService
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal class ConnectPlayback(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var connection: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private val listener = object : MediaController.Listener {
        override fun onDisconnected(controller: MediaController) {
            val current = connection ?: return
            if (current.isDone && runCatching { current.get() }.getOrNull() === controller) connection = null
        }
    }

    private suspend fun player(): Player {
        val future = withContext(Dispatchers.Main.immediate) {
            connection ?: MediaController.Builder(
                context, SessionToken(context, ComponentName(context, RexyPlaybackService::class.java))
            ).setApplicationLooper(main.looper).setListener(listener).buildAsync().also { connection = it }
        }
        try {
            suspendCancellableCoroutine<Unit> { waiting ->
                future.addListener({
                    try {
                        future.get()
                        waiting.resume(Unit)
                    } catch (error: Exception) {
                        waiting.resumeWithException(error)
                    }
                }, { it.run() })
            }
            return withContext(Dispatchers.Main.immediate) {
                checkNotNull(RexyPlaybackService.connectPlayer) { "Playback service unavailable" }
            }
        } catch (error: java.util.concurrent.ExecutionException) {
            close()
            throw error
        }
    }

    suspend fun request(
        operation: String,
        request: JSONObject,
        response: JSONObject,
        authorized: () -> Boolean
    ): JSONObject {
        val player = player()
        val state = withContext(Dispatchers.Main.immediate) {
            check(authorized()) { "USB authorization ended" }
            check(RexyPlaybackService.connectPlayer === player) { "Playback service changed" }
            if (operation != "status" && operation != "artwork") apply(player, operation, request)
            snapshot(player)
        }
        response.put("state", state.json())
        if (operation == "artwork") {
            val encoded = state.source?.let { artwork(it) }
            response.put("artwork", encoded ?: JSONObject.NULL)
            if (encoded != null) response.put("mime", "image/jpeg")
        }
        return response
    }

    private suspend fun artwork(uri: Uri): String? = withContext(Dispatchers.IO) {
        val size = 128
        val source = LocalArtworkReader.Source(uri, null)
        val bitmap = LocalArtworkReader.load(context, source, size) ?: return@withContext null
        val longest = maxOf(bitmap.width, bitmap.height)
        val thumbnail = if (longest <= size) bitmap else Bitmap.createScaledBitmap(
            bitmap, (bitmap.width * size / longest).coerceAtLeast(1),
            (bitmap.height * size / longest).coerceAtLeast(1), true
        )
        ByteArrayOutputStream().use { output ->
            if (thumbnail.compress(Bitmap.CompressFormat.JPEG, 85, output)) {
                Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
            } else null
        }
    }

    fun close() {
        main.post {
            connection?.let(MediaController::releaseFuture)
            connection = null
        }
    }

    private fun apply(player: Player, operation: String, request: JSONObject) {
        fun requireCommand(command: Int) {
            require(player.isCommandAvailable(command)) { "Command unavailable" }
        }
        when (operation) {
            "play", "pause" -> {
                requireCommand(Player.COMMAND_PLAY_PAUSE)
                require(player.currentMediaItem != null) { "Queue is empty" }
                if (operation == "pause") {
                    player.pause()
                } else {
                    if (player.playbackState == Player.STATE_ENDED &&
                        player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                    ) player.seekTo(0)
                    if (player.playbackState == Player.STATE_IDLE &&
                        player.isCommandAvailable(Player.COMMAND_PREPARE)
                    ) player.prepare()
                    player.play()
                }
            }
            "previous" -> {
                requireCommand(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                require(player.hasPreviousMediaItem()) { "No previous track" }
                player.seekToPreviousMediaItem()
                prepareAfterSkip(player)
            }
            "next" -> {
                requireCommand(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                require(player.hasNextMediaItem()) { "No next track" }
                player.seekToNextMediaItem()
                prepareAfterSkip(player)
            }
            "seek" -> {
                requireCommand(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)
                val position = request.get("position_ms")
                require(position is Int || position is Long) { "Expected integer milliseconds" }
                require(player.duration > 0 && (position as Number).toLong() >= 0) { "Invalid seek position" }
                player.seekTo(position.toLong().coerceAtMost(player.duration))
            }
            "shuffle" -> {
                require(player.currentMediaItem?.isMemorySegment != true) { "Memory Radio plays in sequence" }
                requireCommand(Player.COMMAND_SET_SHUFFLE_MODE)
                player.shuffleModeEnabled = request.get("enabled") as? Boolean
                    ?: throw IllegalArgumentException("Expected shuffle boolean")
            }
            "repeat" -> {
                require(player.currentMediaItem?.isMemorySegment != true) { "Memory Radio plays in sequence" }
                requireCommand(Player.COMMAND_SET_REPEAT_MODE)
                player.repeatMode = when (request.getString("mode")) {
                    "off" -> Player.REPEAT_MODE_OFF
                    "one" -> Player.REPEAT_MODE_ONE
                    "all" -> Player.REPEAT_MODE_ALL
                    else -> throw IllegalArgumentException("Invalid repeat mode")
                }
            }
            else -> throw IllegalArgumentException("Unknown playback command")
        }
    }

    private fun prepareAfterSkip(player: Player) {
        if (player.playbackState == Player.STATE_IDLE && player.isCommandAvailable(Player.COMMAND_PREPARE)) {
            player.prepare()
        }
    }

    private fun snapshot(player: Player): Snapshot {
        val item = player.currentMediaItem
        val metadata = player.mediaMetadata
        return Snapshot(
            item?.sourceSongId?.toString() ?: item?.mediaId, metadata.title?.toString()?.take(512), metadata.artist?.toString()?.take(512),
            metadata.albumTitle?.toString()?.take(512), item?.localConfiguration?.uri,
            player.currentPosition.coerceAtLeast(0), player.duration.takeIf { it >= 0 },
            player.isPlaying, player.playWhenReady, player.playbackParameters.speed, player.shuffleModeEnabled,
            player.repeatMode, player.playbackState, item?.memorySegment()
        )
    }

    private data class Snapshot(
        val id: String?, val title: String?, val artist: String?, val album: String?, val source: Uri?,
        val position: Long, val duration: Long?, val playing: Boolean, val playWhenReady: Boolean,
        val speed: Float, val shuffle: Boolean, val repeat: Int, val state: Int, val segment: MemorySegment?
    ) {
        fun json(): JSONObject = JSONObject()
            .put("track", if (id == null) JSONObject.NULL else JSONObject()
                .put("id", id).put("title", title ?: JSONObject.NULL)
                .put("artist", artist ?: JSONObject.NULL).put("album", album ?: JSONObject.NULL))
            .apply {
                segment?.let {
                    put("memory_id", it.memoryId)
                    put("source_position_ms", it.songPosition(position))
                    put("segment_start_ms", it.startMs)
                    put("segment_end_ms", it.endMs)
                }
            }
            .put("playback_mode", if (segment == null) "normal" else "memory_radio")
            .put("position_ms", position).put("duration_ms", duration ?: JSONObject.NULL)
            .put("playing", playing).put("play_when_ready", playWhenReady)
            .put("speed", speed.toDouble()).put("shuffle", shuffle)
            .put("repeat", when (repeat) {
                Player.REPEAT_MODE_ONE -> "one"
                Player.REPEAT_MODE_ALL -> "all"
                else -> "off"
            })
            .put("playback_state", when (state) {
                Player.STATE_BUFFERING -> "buffering"
                Player.STATE_READY -> "ready"
                Player.STATE_ENDED -> "ended"
                else -> "idle"
            })
    }
}
