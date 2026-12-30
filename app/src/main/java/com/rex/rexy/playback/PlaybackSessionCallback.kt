package com.rex.rexy.playback

import android.os.Bundle
import android.os.Process
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.ConnectionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

// Media3 publishes MediaMetadata.extras to controllers, including the platform session.
// A local tag stays with the player and Rexy's in-process controller.
internal val MediaItem.playbackExtras: Bundle?
    get() = localConfiguration?.tag as? Bundle ?: requestMetadata.extras

// MediaController serializes setMediaItems even in-process, dropping local tags.
internal fun MediaItem.toPlaybackRequest(): MediaItem = buildUpon()
    .setRequestMetadata(MediaItem.RequestMetadata.Builder().setExtras(playbackExtras).build())
    .build()

@OptIn(UnstableApi::class)
internal object PlaybackSessionCallback : MediaSession.Callback {
    override fun onConnectAsync(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): ListenableFuture<ConnectionResult> {
        if (!controller.isTrusted) return Futures.immediateFuture(ConnectionResult.reject())
        val result = ConnectionResult.AcceptedResultBuilder(session, controller)
        // Media3 mirrors the in-app notification controller's commands to the platform session.
        if (controller.uid != Process.myUid() || session.isMediaNotificationController(controller)) {
            result.setAvailablePlayerCommands(
                ConnectionResult.DEFAULT_PLAYER_COMMANDS.buildUpon()
                    .remove(Player.COMMAND_SET_MEDIA_ITEM)
                    .remove(Player.COMMAND_CHANGE_MEDIA_ITEMS)
                    .remove(Player.COMMAND_SET_PLAYLIST_METADATA)
                    .remove(Player.COMMAND_GET_TRACKS)
                    .build()
            )
        }
        return Futures.immediateFuture(result.build())
    }

    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        val localItems = mediaItems.map { item ->
            val extras = item.requestMetadata.extras ?: return@map item
            item.buildUpon().setTag(extras).setRequestMetadata(MediaItem.RequestMetadata.EMPTY).build()
        }
        return super.onAddMediaItems(mediaSession, controller, localItems)
    }
}
