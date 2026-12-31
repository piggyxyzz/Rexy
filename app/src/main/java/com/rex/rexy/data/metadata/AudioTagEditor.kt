package com.rex.rexy.data.metadata

import android.Manifest
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.StatFs
import android.system.Os
import android.provider.MediaStore
import androidx.room.withTransaction
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.MusicCollections
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.SongFileIdentity
import com.rex.rexy.data.local.SongKey
import com.rex.rexy.data.local.indexStamp
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.local.withEmbeddedTags
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LyricsTimingStore
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal class AudioTagEditor(private val context: Context) {
    sealed interface Result {
        data class Saved(val song: LocalSong) : Result
        data class NeedsConsent(val sender: IntentSender) : Result
        data object NeedsLegacyConsent : Result
        data object Recovered : Result
    }

    suspend fun save(song: LocalSong, edit: AudioTagEdit): Result = withContext(Dispatchers.IO) {
        edits.withLock {
            val path = song.mediaPath ?: throw TagEditException("The file is unavailable for editing.")
            val extension = File(path).extension.lowercase(Locale.ROOT)
            if (extension !in formats) throw TagEditException("Rexy can edit MP3, FLAC, and M4A files.")
            val uri = if (Build.VERSION.SDK_INT >= 30 && song.mediaVolume != null) {
                ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(song.mediaVolume), song.id)
            } else song.uri
            checkTarget(uri, path)
            if (Build.VERSION.SDK_INT <= 28 &&
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                return@withLock Result.NeedsLegacyConsent
            }
            val target = try {
                openAudio(context, uri, "rw")
            } catch (error: SecurityException) {
                return@withLock when {
                    Build.VERSION.SDK_INT >= 30 -> Result.NeedsConsent(
                        MediaStore.createWriteRequest(context.contentResolver, listOf(uri)).intentSender
                    )
                    Build.VERSION.SDK_INT == 29 && error is RecoverableSecurityException ->
                        Result.NeedsConsent(error.userAction.actionIntent.intentSender)
                    else -> throw TagEditException("Android did not grant access to edit this file.", error)
                }
            }
            val journal = AudioTagJournal(File(context.noBackupFilesDir, "audio-tag-edits"), path, extension)
            var saved: LocalSong? = null
            target.use {
                if (!withContext(NonCancellable) { journal.recover(target, acceptCompleted = true) }) {
                    checkTarget(uri, path)
                    val library = LocalSongReader.read(context)
                    val current = library.singleOrNull { it.uri == song.uri && it.mediaPath == path &&
                        it.stableKey == song.stableKey && it.tagKey == song.tagKey }
                        ?: throw TagEditException("The library item changed. Reopen Song information and try again.")
                    if (library.count { it.stableKey == current.stableKey } != 1 ||
                        library.count { it.mediaPath == path } != 1) {
                        throw TagEditException("Another file shares this song’s identity. Rexy kept both files untouched.")
                    }
                    val db = RexyDatabase.create(context)
                    val identities = db.songFileIdentities()
                    val candidates = identities.candidates(path, current.tagKey, current.stableKey)
                    val identity = candidates.singleOrNull { it.songKey == current.stableKey }
                    val relocated = identity?.takeIf { it.path.isNotEmpty() && it.path != path }
                    if (candidates.any { it.path == path && it.songKey != current.stableKey } ||
                        relocated != null && (current.persistentKey != relocated.songKey ||
                            current.tagRevision != relocated.revision ||
                            library.any { it.mediaPath == relocated.path })) {
                        throw TagEditException("This location is linked to another saved song identity.")
                    }
                    MusicCollections.prepareForBackup(context)
                    LyricsRepository.prepareForBackup(context)
                    LyricsTimingStore.prepare(context)
                    try {
                        journal.discardUnarmed()
                        journal.prepare(target)
                        val fingerprint = audioDigest(context, Uri.fromFile(journal.original))
                        if (identity != null && identity.audioDigest != fingerprint) {
                            throw TagEditException("The audio file was replaced during editing.")
                        }
                        if (candidates.any { it.songKey != current.stableKey && it.audioDigest == fingerprint }) {
                            throw TagEditException("Another file shares this song’s identity. Rexy kept both files untouched.")
                        }
                        val tags = stageAudioTags(context, journal.edited, edit, fingerprint)
                        val updated = current.withEmbeddedTags(tags).copy(
                            persistentKey = current.stableKey, tagRevision = UUID.randomUUID().toString(),
                            enrichedMetadata = null
                        )
                        ensureActive()
                        withContext(NonCancellable) {
                            checkTarget(uri, path)
                            ensureDestinationSpace(journal, path)
                            val hash = journal.arm(target)
                            try {
                                // Keep the key resolvable if the process stops between the file write and Room commit.
                                if (identity?.path != path) {
                                    identities.put(relocated?.copy(path = path, indexStamp = "")
                                        ?: SongFileIdentity(current.stableKey, path, current.tagKey, fingerprint))
                                }
                                checkTarget(uri, path)
                                openAudio(context, uri, "r").use { currentFd ->
                                    val currentStat = Os.fstat(currentFd.fileDescriptor)
                                    val targetStat = Os.fstat(target.fileDescriptor)
                                    if (currentStat.st_dev != targetStat.st_dev || currentStat.st_ino != targetStat.st_ino) {
                                        throw TagEditException("The audio file was replaced during editing.")
                                    }
                                }
                                journal.writeVerified(target, journal.edited, hash)
                                db.withTransaction {
                                    identities.put(SongFileIdentity(updated.stableKey, path, updated.tagKey, fingerprint, updated.tagRevision))
                                    db.playback().identifyEditedTrack(current.uri.toString(), current.stableKey)
                                    db.musicMetadata().invalidate(current.metadataKey)
                                    edit.recording?.takeIf {
                                        SongKey.normalize(it.title) == SongKey.normalize(updated.title) &&
                                            SongKey.normalize(it.artist) == SongKey.normalize(updated.artist)
                                    }?.let {
                                        db.musicMetadata().save(MusicMetadataEntry.matched(updated.metadataKey, it))
                                    }
                                }
                            } catch (failure: Exception) {
                                try {
                                    journal.recover(target, acceptCompleted = false)
                                } catch (recovery: Exception) {
                                    recovery.addSuppressed(failure)
                                    throw TagEditException("The write was interrupted. Rexy kept a recovery copy. Open Edit information and try again.", recovery)
                                }
                                if (relocated != null) {
                                    runCatching { identities.put(relocated) }.onFailure(failure::addSuppressed)
                                }
                                throw TagEditException("The tags couldn’t be saved. Rexy restored the original file.", failure)
                            }
                            journal.clear()
                            saved = updated
                        }
                    } finally {
                        journal.discardUnarmed()
                    }
                }
            }
            val rescanned = withContext(NonCancellable) { rescan(path) }
            val updated = saved ?: return@withLock Result.Recovered
            val indexed = runCatching {
                rescanned?.let { LocalSongReader.readById(context, ContentUris.parseId(it)) }
            }.getOrNull()?.takeIf { it.stableKey == updated.stableKey && it.tagKey == updated.tagKey }
            indexed?.indexStamp()?.let { stamp ->
                runCatching { RexyDatabase.create(context).songFileIdentities().markIndexed(updated.stableKey, updated.tagRevision, stamp) }
            }
            Result.Saved(indexed ?: updated)
        }
    }

    private fun checkTarget(uri: Uri, path: String) {
        val actual = context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
        if (actual != path) throw TagEditException("The audio file moved or was removed.")
    }

    private fun ensureDestinationSpace(journal: AudioTagJournal, path: String) {
        val growth = journal.edited.length() - journal.original.length()
        val parent = File(path).parent ?: return
        val available = runCatching { StatFs(parent).availableBytes }.getOrNull()
        if (growth > 0 && available != null && available < growth) {
            throw TagEditException("Free up space on the audio file’s storage and try again.")
        }
    }

    private suspend fun rescan(path: String): Uri? = withTimeoutOrNull(5_000L) {
        suspendCancellableCoroutine { continuation ->
            try {
                MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, uri ->
                    if (continuation.isActive) continuation.resume(uri)
                }
            } catch (_: RuntimeException) {
                continuation.resume(null)
            }
        }
    }

    private companion object {
        val edits = Mutex()
        val formats = setOf("mp3", "flac", "m4a")
    }
}
