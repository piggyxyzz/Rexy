package com.rex.rexy.playback

import android.content.Context
import android.database.sqlite.SQLiteCantOpenDatabaseException
import android.database.sqlite.SQLiteDiskIOException
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.system.ErrnoException
import android.system.OsConstants
import android.util.Log
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import com.rex.rexy.data.local.LegacyImport
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.ListeningSong
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.SongKey
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.local.PlaybackCheckpoint
import com.rex.rexy.data.local.PlaybackQueueEntry
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.hasMusicReadPermission
import org.json.JSONArray
import java.io.FileNotFoundException
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.Executors

internal const val PLAYBACK_SONG_KEY = "rexy.playback.songKey"
internal const val PLAYBACK_SONG_URI = "rexy.playback.songUri"
internal const val PLAYBACK_MEDIA_VOLUME = "rexy.playback.mediaVolume"

internal data class SavedPlayback(
    val queue: List<PlaybackQueueEntry>,
    val currentIndex: Int,
    val positionMs: Long,
    val listeningSongs: Map<Int, ListeningSong> = emptyMap()
) {
    companion object {
        val Empty = SavedPlayback(emptyList(), -1, 0L)
    }
}

internal data class PlaybackLoadResult(
    val snapshot: SavedPlayback?,
    val waitingForMusicAccess: Boolean = false,
    val waitingForStorage: Boolean = false
)

// Confined to the player's application thread.
internal class PlaybackRestoration {
    private enum class State { Waiting, Loading, Finished }

    private var state = State.Waiting
    private var libraryRevision = 0L
    private var attemptedRevision = -1L
    private var waitingForStorage = false
    val pending: Boolean get() = state != State.Finished
    val waitingForMusicAccess: Boolean get() = state == State.Waiting && !waitingForStorage
    val needsLibraryRetry: Boolean get() =
        state == State.Waiting && waitingForStorage && attemptedRevision != libraryRevision

    fun libraryChanged() {
        libraryRevision++
    }

    fun start(hasMusicAccess: Boolean): Boolean {
        if (state != State.Waiting) return false
        if (!hasMusicAccess) {
            waitingForStorage = false
            return false
        }
        if (waitingForStorage && attemptedRevision == libraryRevision) return false
        attemptedRevision = libraryRevision
        state = State.Loading
        return true
    }

    fun complete(waitingForMusicAccess: Boolean, waitingForStorage: Boolean = false): Boolean {
        if (state != State.Loading) return false
        this.waitingForStorage = !waitingForMusicAccess &&
            (waitingForStorage || attemptedRevision != libraryRevision)
        state = if (waitingForMusicAccess || this.waitingForStorage) State.Waiting else State.Finished
        return state == State.Finished
    }

    fun supersede() {
        state = State.Finished
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal class PlaybackQueueSnapshot(val timeline: Timeline) {
    // Only the persistence worker materializes a snapshot. Checkpoints share its rows.
    val entries: List<PlaybackQueueEntry>? by lazy(LazyThreadSafetyMode.NONE) {
        QueueStartupProfile.measure("service_snapshot", timeline.windowCount) {
            val window = Timeline.Window()
            val entries = ArrayList<PlaybackQueueEntry>(timeline.windowCount)
            for (i in 0 until timeline.windowCount) {
                val item = timeline.getWindow(i, window).mediaItem
                val uri = item.localConfiguration?.uri
                if (item.isMemorySegment || uri == null || item.mediaId.toLongOrNull() == null) {
                    Log.w("RexyPlaybackStore", "Queue contains an unsupported item")
                    return@measure null
                }
                entries.add(
                    PlaybackQueueEntry(
                        queueIndex = i,
                        mediaId = item.mediaId,
                        uri = uri.toString(),
                        title = item.mediaMetadata.title?.toString().orEmpty(),
                        artist = item.mediaMetadata.artist?.toString().orEmpty(),
                        songKey = item.mediaMetadata.extras?.getString(PLAYBACK_SONG_KEY),
                        mediaVolume = item.mediaMetadata.extras?.getString(PLAYBACK_MEDIA_VOLUME)
                    )
                )
            }
            entries
        }
    }
}

/** All database reads, legacy parsing and writes happen on one worker. */
internal object PlaybackPersistence {
    private const val TAG = "RexyPlaybackStore"
    private const val PREFS = "rexy_playback_state"
    private const val IMPORT_KEY = "rexy_playback_state:queue"
    private val worker = Executors.newSingleThreadExecutor()

    // Only accessed on the worker. A failed write never advances this cache.
    private var committed: SavedPlayback? = null

    fun load(context: Context, storageIndexing: Boolean, onLoaded: (PlaybackLoadResult) -> Unit) {
        val app = context.applicationContext
        worker.execute {
            if (!app.hasMusicReadPermission()) {
                onLoaded(PlaybackLoadResult(null, waitingForMusicAccess = true))
                return@execute
            }
            val result = try {
                val db = RexyDatabase.create(app)
                importLegacy(app, db)
                db.runInTransaction(Callable {
                    val dao = db.playback()
                    val queue = dao.readQueue()
                    val checkpoint = dao.readCheckpoint()
                    if (queue.isEmpty()) {
                        SavedPlayback.Empty
                    } else {
                        SavedPlayback(
                            queue,
                            (checkpoint?.currentIndex ?: 0)
                                .coerceIn(0, queue.lastIndex),
                            (checkpoint?.positionMs ?: 0L).coerceAtLeast(0L)
                        )
                    }
                }).also { committed = it }.let { saved ->
                    if (saved.queue.isEmpty()) PlaybackLoadResult(saved)
                    else resolveRestoredSongs(app, saved, storageIndexing)
                }
            } catch (e: Exception) {
                committed = null
                Log.e(TAG, "Unable to restore playback", e)
                PlaybackLoadResult(null)
            }
            onLoaded(if (result.snapshot == SavedPlayback.Empty || app.hasMusicReadPermission()) {
                result
            } else {
                PlaybackLoadResult(null, waitingForMusicAccess = true)
            })
        }
    }

    private fun resolveRestoredSongs(app: Context, saved: SavedPlayback, storageIndexing: Boolean): PlaybackLoadResult {
        val library = try {
            LocalSongReader.read(app)
        } catch (e: RuntimeException) {
            if (e !is IllegalStateException && e !is SecurityException &&
                e !is SQLiteDiskIOException && e !is SQLiteCantOpenDatabaseException
            ) throw e
            Log.w(TAG, "Music library unavailable during playback restore", e)
            return PlaybackLoadResult(null, waitingForStorage = true)
        }
        return resolvePlaybackCheckpoint(saved, library, storage = {
            readPlaybackStorage(app, storageIndexing)
        }) { song ->
            try {
                app.contentResolver.openFileDescriptor(song.uri, "r")?.use { PlaybackFile.Readable }
                    ?: PlaybackFile.Unavailable
            } catch (e: FileNotFoundException) {
                val errno = (e.cause as? ErrnoException)?.errno
                if (errno == null || errno == OsConstants.ENOENT || errno == OsConstants.ENOTDIR) {
                    PlaybackFile.Missing
                } else PlaybackFile.Unavailable
            } catch (_: IOException) {
                PlaybackFile.Unavailable
            } catch (_: SecurityException) {
                PlaybackFile.Unavailable
            } catch (_: IllegalStateException) {
                PlaybackFile.Unavailable
            }
        }
    }

    fun save(context: Context, snapshot: SavedPlayback) = enqueueSave(context) { snapshot }

    fun save(context: Context, queue: PlaybackQueueSnapshot, index: Int, positionMs: Long,
             onSaved: ((Boolean) -> Unit)? = null) =
        enqueueSave(context, onSaved) {
            val entries = queue.entries ?: return@enqueueSave null
            if (entries.isEmpty()) SavedPlayback.Empty else SavedPlayback(entries, index, positionMs)
        }

    private fun enqueueSave(context: Context, onSaved: ((Boolean) -> Unit)? = null, materialize: () -> SavedPlayback?) {
        val app = context.applicationContext
        worker.execute {
            try {
                val snapshot = materialize() ?: run { onSaved?.invoke(false); return@execute }
                val previous = committed
                if (previous == snapshot) { onSaved?.invoke(true); return@execute }

                val db = RexyDatabase.create(app)
                val dao = db.playback()
                QueueStartupProfile.measure("queue_db_transaction", snapshot.queue.size) {
                    db.runInTransaction(Runnable {
                        if (previous == null) {
                            dao.clearQueue()
                            if (snapshot.queue.isNotEmpty()) dao.putQueue(snapshot.queue)
                        } else if (previous.queue !== snapshot.queue &&
                            previous.queue != snapshot.queue
                        ) {
                            val changed = snapshot.queue.filterIndexed { index, entry ->
                                previous.queue.getOrNull(index) != entry
                            }
                            if (changed.isNotEmpty()) {
                                dao.putQueue(changed)
                            }
                            if (snapshot.queue.size < previous.queue.size) {
                                dao.removeTail(snapshot.queue.size)
                            }
                        }
                        dao.putCheckpoint(
                            PlaybackCheckpoint(
                                currentIndex = snapshot.currentIndex,
                                positionMs = snapshot.positionMs
                            )
                        )
                        // A new explicit queue supersedes any unreadable legacy data.
                        if (previous == null) {
                            db.collections().markImported(LegacyImport(IMPORT_KEY))
                        }
                    })
                }
                committed = snapshot
                onSaved?.invoke(true)
            } catch (e: Exception) {
                onSaved?.invoke(false)
                Log.e(TAG, "Unable to save playback", e)
            }
        }
    }

    private fun importLegacy(context: Context, db: RexyDatabase) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        db.runInTransaction(Runnable {
            val collections = db.collections()
            if (collections.importCount(IMPORT_KEY) > 0) return@Runnable

            val raw = prefs.getString("queue", null)
            val dao = db.playback()
            val queue = mutableListOf<PlaybackQueueEntry>()
            val originalIndices = mutableListOf<Int>()
            if (raw != null) {
                // If parsing fails, roll back. Keep the original preferences.
                val array = JSONArray(raw)
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val uri = item.optString("uri")
                    if (id.toLongOrNull() == null || uri.isBlank()) continue
                    originalIndices.add(i)
                    queue.add(
                        PlaybackQueueEntry(
                            queueIndex = queue.size,
                            mediaId = id,
                            uri = uri,
                            title = item.optString("title"),
                            artist = item.optString("artist")
                        )
                    )
                }
            }

            val oldIndex = prefs.getInt("index", 0).coerceAtLeast(0)
            val exactIndex = originalIndices.indexOf(oldIndex)
            val index = if (queue.isEmpty()) -1 else if (exactIndex >= 0) {
                exactIndex
            } else {
                originalIndices.indexOfFirst { it >= oldIndex }
                    .takeIf { it >= 0 } ?: queue.lastIndex
            }
            // If the previous track is invalid, don't seek into a different song.
            val position = if (exactIndex >= 0) {
                prefs.getLong("positionMs", 0L).coerceAtLeast(0L)
            } else 0L

            dao.clearQueue()
            if (queue.isNotEmpty()) dao.putQueue(queue)
            dao.putCheckpoint(
                PlaybackCheckpoint(currentIndex = index, positionMs = position)
            )
            collections.markImported(LegacyImport(IMPORT_KEY))
            Log.i(TAG, "Imported ${queue.size} playback queue entries")
        })
    }
}

internal enum class PlaybackFile { Readable, Missing, Unavailable }

internal data class PlaybackStorage(
    val mountedVolumes: Set<String>?,
    val recentVolumes: Set<String> = emptySet(),
    val indexing: Boolean = false,
    val externalAvailable: Boolean = true
) {
    fun mayBeUnavailable(entry: PlaybackQueueEntry, indexedVolume: String?, libraryEmpty: Boolean): Boolean {
        val uri = Uri.parse(entry.uri)
        if (uri.authority != MediaStore.AUTHORITY) return false
        if (!externalAvailable || indexing || libraryEmpty) return true
        val mounted = mountedVolumes ?: return false
        val volume = entry.mediaVolume ?: indexedVolume
            ?: uri.pathSegments.firstOrNull()?.takeUnless { it == "external" }
        return if (volume != null) volume !in mounted else recentVolumes.any { it !in mounted }
    }
}

private fun readPlaybackStorage(context: Context, storageIndexing: Boolean): PlaybackStorage {
    val mounted = if (Build.VERSION.SDK_INT >= 29) {
        runCatching { MediaStore.getExternalVolumeNames(context) }.getOrElse { emptySet() }
    } else null
    val recent = if (Build.VERSION.SDK_INT >= 30) {
        runCatching { MediaStore.getRecentExternalVolumeNames(context) }.getOrElse { emptySet() }
    } else emptySet()
    val scanning = storageIndexing || try {
        context.contentResolver.query(MediaStore.getMediaScannerUri(), null, null, null, null)
            ?.use { it.moveToFirst() && !it.isNull(0) } == true
    } catch (_: RuntimeException) {
        false
    }
    val available = mounted?.isNotEmpty() ?: (Environment.getExternalStorageState() in
        setOf(Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY))
    return PlaybackStorage(mounted, recent, scanning, available)
}

internal fun resolvePlaybackCheckpoint(
    saved: SavedPlayback,
    library: List<LocalSong>,
    storage: () -> PlaybackStorage,
    read: (LocalSong) -> PlaybackFile
): PlaybackLoadResult {
    val volumes by lazy(storage)
    val files = mutableMapOf<Uri, PlaybackFile>()
    var waitForStorage = false
    val restored = resolvePlaybackQueue(saved, library, onMissing = { entry, candidates ->
        if (!waitForStorage) {
            val indexedVolume = candidates.firstOrNull { it.uri.toString() == entry.uri }?.mediaVolume
            waitForStorage = candidates.any { files[it.uri] == PlaybackFile.Unavailable } ||
                volumes.mayBeUnavailable(entry, indexedVolume, library.isEmpty())
        }
    }) { song ->
        !waitForStorage && files.getOrPut(song.uri) { read(song) } == PlaybackFile.Readable
    }
    // Retain the original index and position until temporarily unavailable entries can be resolved.
    return if (waitForStorage) PlaybackLoadResult(null, waitingForStorage = true)
    else PlaybackLoadResult(restored.takeIf { it.queue.isNotEmpty() })
}

internal fun resolvePlaybackQueue(
    saved: SavedPlayback,
    library: List<LocalSong>,
    onMissing: (PlaybackQueueEntry, List<LocalSong>) -> Unit = { _, _ -> },
    isReadable: (LocalSong) -> Boolean
): SavedPlayback {
    val byKey = library.groupBy { it.stableKey }
    val byUri = library.associateBy { it.uri.toString() }
    val resolved = saved.queue.mapIndexedNotNull { index, entry ->
        val atUri = byUri[entry.uri]
        val exact = if (entry.songKey != null) {
            atUri?.takeIf { it.stableKey == entry.songKey }
        } else {
            // Pre-key checkpoints contain only URI, title and artist.
            atUri?.takeIf {
                SongKey.normalize(it.title) == SongKey.normalize(entry.title) &&
                    SongKey.normalize(it.artist) == SongKey.normalize(entry.artist)
            }
        }
        val portable = byKey[entry.songKey]?.singleOrNull()
        val song = exact?.takeIf(isReadable) ?: portable?.takeIf(isReadable)
        if (song == null) {
            onMissing(entry, listOfNotNull(exact, portable))
            return@mapIndexedNotNull null
        }
        index to song
    }
    if (resolved.isEmpty()) return SavedPlayback.Empty
    val current = resolved.indexOfFirst { it.first >= saved.currentIndex }
        .takeIf { it >= 0 } ?: resolved.lastIndex
    val position = if (resolved[current].first == saved.currentIndex) {
        saved.positionMs.coerceIn(0L, resolved[current].second.durationMs.takeIf { it > 0L } ?: Long.MAX_VALUE)
    } else 0L
    return SavedPlayback(
        queue = resolved.mapIndexed { index, (_, song) ->
            PlaybackQueueEntry(index, song.id.toString(), song.uri.toString(), song.title,
                song.artist, song.stableKey, song.mediaVolume)
        },
        currentIndex = current,
        positionMs = position,
        listeningSongs = resolved.mapIndexed { index, (_, song) -> index to ListeningSong(song) }.toMap()
    )
}
