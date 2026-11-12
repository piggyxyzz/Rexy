package com.rex.rexy.playback

import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.common.Player
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.ListeningHistoryStore
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class RexyPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null

    private val historyWriter = Executors.newSingleThreadExecutor()

    // Persist the previous playback session.
    private val playbackPrefs by lazy {
        getSharedPreferences(
            "rexy_playback_state",
            Context.MODE_PRIVATE
        )
    }

    // Save playback position every five seconds.
    private val saveHandler = Handler(Looper.getMainLooper())

    private val positionSaver = object : Runnable {
        override fun run() {
            mediaSession?.player?.let { savePosition(it) }
            saveHandler.postDelayed(this, 5_000L)
        }
    }

    private val persistenceListener = object : Player.Listener {
        override fun onEvents(
            player: Player,
            events: Player.Events
        ) {
            if (events.contains(Player.EVENT_TIMELINE_CHANGED)) {
                saveQueue(player)
            }

            if (
                events.contains(Player.EVENT_TIMELINE_CHANGED) ||
                events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
                events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION) ||
                events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)
            ) {
                savePosition(player)
            }
        }
    }

    private fun saveQueue(player: Player) {
        if (player.mediaItemCount == 0) {
            playbackPrefs.edit().clear().apply()
            return
        }

        val array = JSONArray()

        for (i in 0 until player.mediaItemCount) {
            val item = player.getMediaItemAt(i)
            val uri = item.localConfiguration?.uri ?: return

            array.put(
                JSONObject().apply {
                    put("id", item.mediaId)
                    put("uri", uri.toString())
                    put(
                        "title",
                        item.mediaMetadata.title?.toString().orEmpty()
                    )
                    put(
                        "artist",
                        item.mediaMetadata.artist?.toString().orEmpty()
                    )
                }
            )
        }

        playbackPrefs.edit()
            .putString("queue", array.toString())
            .apply()
    }

    private fun savePosition(player: Player) {
        if (player.mediaItemCount == 0) return

        playbackPrefs.edit()
            .putInt("index", player.currentMediaItemIndex)
            .putLong(
                "positionMs",
                player.currentPosition.coerceAtLeast(0L)
            )
            .apply()
    }

    private fun restoreQueue(player: ExoPlayer) {
        val saved = playbackPrefs.getString("queue", null)
            ?: return

        try {
            val array = JSONArray(saved)
            val items = mutableListOf<MediaItem>()

            for (i in 0 until array.length()) {
                val entry = array.optJSONObject(i) ?: continue
                val id = entry.optString("id")
                val uri = entry.optString("uri")

                if (id.toLongOrNull() == null || uri.isBlank()) {
                    continue
                }

                items.add(
                    MediaItem.Builder()
                        .setMediaId(id)
                        .setUri(Uri.parse(uri))
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(entry.optString("title"))
                                .setArtist(entry.optString("artist"))
                                .setMediaType(
                                    MediaMetadata.MEDIA_TYPE_MUSIC
                                )
                                .build()
                        )
                        .build()
                )
            }

            if (items.isEmpty()) return

            val index = playbackPrefs
                .getInt("index", 0)
                .coerceIn(0, items.lastIndex)

            val position = playbackPrefs
                .getLong("positionMs", 0L)
                .coerceAtLeast(0L)

            player.setMediaItems(items, index, position)
            player.prepare()

            // Never autoplay on a cold launch.
            player.pause()

        } catch (e: Exception) {
            Log.w(
                "RexyPlayback",
                "Could not restore previous playback",
                e
            )
        }
    }


    private var lastRecordedUri: android.net.Uri? = null

    private val historyListener = object : Player.Listener {

        override fun onEvents(
            player: Player,
            events: Player.Events
        ) {
            // Only record songs that actually start playing.
            if (!player.isPlaying) return

            val item = player.currentMediaItem ?: return
            val id = item.mediaId.toLongOrNull() ?: return
            val uri = item.localConfiguration?.uri ?: return

            // Do not count repeated state events or pause/resume.
            if (uri == lastRecordedUri) return

            lastRecordedUri = uri

            val song = LocalSong(
                id = id,
                title = item.mediaMetadata.title
                    ?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Unknown title",
                artist = item.mediaMetadata.artist
                    ?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: "Unknown artist",
                durationMs = player.duration
                    .takeIf { it > 0L } ?: 0L,
                uri = uri
            )

            historyWriter.execute {
                ListeningHistoryStore.record(
                    applicationContext,
                    song
                )
            }
        }
    }


    override fun onCreate() {
        super.onCreate()

        val player = ExoPlayer.Builder(this).build()

        // Restore the previous queue before registering listeners.
        restoreQueue(player)

        player.addListener(historyListener)
        player.addListener(persistenceListener)

        mediaSession = MediaSession.Builder(
            this,
            player
        ).build()

        saveHandler.postDelayed(positionSaver, 5_000L)
    }

    override fun onGetSession(
        controllerInfo: MediaSession.ControllerInfo
    ): MediaSession? {
        return mediaSession
    }

    override fun onDestroy() {
        saveHandler.removeCallbacks(positionSaver)

        mediaSession?.run {
            savePosition(player)

            player.removeListener(historyListener)
            player.removeListener(persistenceListener)

            player.release()
            release()
        }

        historyWriter.shutdown()
        mediaSession = null
        super.onDestroy()
    }
}