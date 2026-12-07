package com.rex.rexy.data.local

import android.content.Context
import android.util.Log
import java.util.concurrent.Executors

/** A finished listen, before it is matched to library metadata. */
data class PlayEventDraft(
    val mediaId: Long,
    val fallbackTitle: String,
    val fallbackArtist: String,
    val startedAtMs: Long,
    val listenedMs: Long,
    val completed: Boolean
)

/**
 * Append-only log of what was actually listened to.
 *
 * Nothing reads this yet on purpose: stats, "forgotten favorites" and
 * recaps can only be built from history that was already being collected.
 *
 * A "play" for statistics should be defined at query time (for example
 * listenedMs >= min(30 s, durationMs / 2)), never baked into what is stored.
 */
object PlayEventStore {

    private const val TAG = "RexyPlayEvents"

    // One worker keeps writes ordered and off the main thread.
    private val worker = Executors.newSingleThreadExecutor()

    fun record(context: Context, draft: PlayEventDraft) {
        val appContext = context.applicationContext

        worker.execute {
            try {
                val song = resolveSong(appContext, draft)

                RexyDatabase.create(appContext)
                    .playEvents()
                    .insert(
                        PlayEvent(
                            songKey = song.stableKey,
                            title = song.title,
                            artist = song.artist,
                            album = song.album,
                            durationMs = song.durationMs,
                            startedAtMs = draft.startedAtMs,
                            listenedMs = draft.listenedMs,
                            completed = draft.completed
                        )
                    )
            } catch (e: Exception) {
                Log.e(TAG, "Could not record play event", e)
            }
        }
    }

    /**
     * Prefer the library's own tags so the key matches what the rest of the
     * app computes for the same file. Fall back to the player's metadata if
     * the file is gone or permission was revoked mid-session.
     */
    private fun resolveSong(
        context: Context,
        draft: PlayEventDraft
    ): LocalSong {
        val fromLibrary = try {
            LocalSongReader.readById(context, draft.mediaId)
        } catch (e: Exception) {
            Log.w(TAG, "Library lookup failed", e)
            null
        }

        return fromLibrary ?: LocalSong(
            id = draft.mediaId,
            title = draft.fallbackTitle,
            artist = draft.fallbackArtist,
            durationMs = 0L,
            uri = android.net.Uri.EMPTY
        )
    }
}
