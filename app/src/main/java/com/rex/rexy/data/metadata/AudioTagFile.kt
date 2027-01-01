package com.rex.rexy.data.metadata

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.kyant.taglib.TagLib
import com.rex.rexy.data.local.lowerHex
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest

internal class TagEditException(message: String, cause: Throwable? = null) : IOException(message, cause)

internal data class AudioTagEdit(
    val title: String,
    val artist: String,
    // Null leaves the embedded value untouched. A blank edit removes it.
    val album: String?,
    val year: String?,
    val recording: MusicMetadata?,
    val expectedFields: Map<String, List<String>>? = null
) {
    fun properties(): Map<String, String> = buildMap {
        if (title != expectedFields?.get("TITLE")?.firstOrNull()) put("TITLE", title.trim())
        if (artist != expectedFields?.get("ARTIST")?.firstOrNull()) put("ARTIST", artist.trim())
        album?.let { put("ALBUM", it.trim()) }
        year?.let { put("DATE", it.trim()) }
    }
}

private val editableTagNames = setOf("TITLE", "ARTIST", "ALBUM", "DATE")

internal fun editableFields(properties: Map<String, List<String>>) =
    properties.filterKeys { it in editableTagNames }

internal fun readEmbeddedTags(context: Context, uri: Uri): Map<String, List<String>> =
    (withTagFile(context, uri, "r") { TagLib.getMetadata(it, false) }
        ?: throw TagEditException("Rexy couldn’t read the embedded tags."))
        .propertyMap.mapValues { it.value.toList() }

internal fun <T> withTagFile(context: Context, uri: Uri, mode: String, operation: (Int) -> T): T =
    openAudio(context, uri, mode).use { descriptor ->
        // TagLib's native FileStream takes ownership and closes the raw descriptor.
        operation(descriptor.detachFd())
    }

internal fun actualDuration(context: Context, uri: Uri): Long = MediaMetadataRetriever().let { reader ->
    try {
        reader.setDataSource(context, uri)
        reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
    } finally {
        reader.release()
    }
}

internal fun openAudio(context: Context, uri: Uri, mode: String): ParcelFileDescriptor =
    if (uri.scheme == "file") {
        ParcelFileDescriptor.open(File(requireNotNull(uri.path)),
            if (mode == "r") ParcelFileDescriptor.MODE_READ_ONLY else ParcelFileDescriptor.MODE_READ_WRITE)
    } else {
        context.contentResolver.openFileDescriptor(uri, mode) ?: throw TagEditException("The audio file is unavailable.")
    }

internal fun stageAudioTags(context: Context, file: File, edit: AudioTagEdit, originalAudioDigest: String): Map<String, List<String>> {
    val changed = edit.properties()
    if (edit.title.isBlank() || edit.artist.isBlank() ||
        changed.values.any { it.length > 200 || it.any(Char::isISOControl) } ||
        !edit.year.isNullOrBlank() && !edit.year.trim().matches(Regex("[0-9]{4}"))) {
        throw TagEditException("Enter a title and artist, and use four digits for the optional year.")
    }
    val uri = Uri.fromFile(file)
    val before = withTagFile(context, uri, "r") { TagLib.getMetadata(it, true) }
        ?: throw TagEditException("This audio file’s tag layout is unsupported.")
    if (edit.expectedFields != null && editableFields(before.propertyMap.mapValues { it.value.toList() }) != edit.expectedFields) {
        throw TagEditException("The embedded tags changed. Reopen Song information and try again.")
    }
    val properties = HashMap(before.propertyMap)
    changed.forEach { (name, value) ->
        if (value.isEmpty()) properties.remove(name)
        else if (properties[name]?.firstOrNull() != value) properties[name] = arrayOf(value)
    }
    val expected = properties.mapValues { it.value.toList() }
    withTagFile(context, uri, "rw") { fd ->
        if (!TagLib.savePropertyMap(fd, properties)) {
            throw TagEditException("This audio file’s tags couldn’t be written.")
        }
    }
    val after = withTagFile(context, uri, "r") { TagLib.getMetadata(it, true) }
        ?: throw TagEditException("The updated tags couldn’t be read back.")
    val picturesPreserved = before.pictures.size == after.pictures.size &&
        before.pictures.zip(after.pictures).all { (old, new) ->
            old.data.contentEquals(new.data) && old.description == new.description &&
                old.pictureType == new.pictureType && old.mimeType == new.mimeType
        }
    val tags = after.propertyMap.mapValues { it.value.toList() }
    if (!picturesPreserved) throw TagEditException("Embedded artwork couldn’t be verified. The original file was kept.")
    verifyAudioTags(expected, tags)
    if (audioDigest(context, uri) != originalAudioDigest) {
        throw TagEditException("The encoded audio couldn’t be verified. The original file was kept.")
    }
    return tags
}

internal fun verifyAudioTags(expected: Map<String, List<String>>, tags: Map<String, List<String>>) {
    val differences = (expected.keys + tags.keys).filter { name ->
        val desired = expected[name]
        val actual = tags[name]
        // ID3 can expose the same protected text from a legacy frame and its standard equivalent.
        if (name in editableTagNames) desired != actual else desired?.distinct() != actual?.distinct()
    }
    if (differences.isNotEmpty()) {
        throw TagEditException("The updated tags couldn’t be verified (${differences.joinToString(limit = 4)}). The original file was kept.")
    }
}

internal fun audioDigest(context: Context, uri: Uri): String {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, uri, null)
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteBuffer.allocateDirect(1024 * 1024)
        val length = ByteBuffer.allocate(Int.SIZE_BYTES)
        fun number(value: Int) {
            length.clear()
            length.putInt(value)
            digest.update(length.array())
        }
        fun bytes(value: ByteBuffer) {
            number(value.remaining())
            digest.update(value)
        }
        var samples = false
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (!mime.startsWith("audio/")) continue
            bytes(ByteBuffer.wrap(mime.toByteArray()))
            number(format.getInteger(MediaFormat.KEY_SAMPLE_RATE))
            number(format.getInteger(MediaFormat.KEY_CHANNEL_COUNT))
            var codecIndex = 0
            while (true) {
                val data = format.getByteBuffer("csd-$codecIndex") ?: break
                bytes(data.duplicate())
                codecIndex++
            }
            number(-1)
            extractor.selectTrack(index)
            extractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                if (size > buffer.capacity() || extractor.sampleTrackIndex != index) {
                    throw TagEditException("The audio stream couldn’t be verified.")
                }
                buffer.position(0)
                buffer.limit(size)
                bytes(buffer)
                samples = true
                extractor.advance()
            }
            number(-1)
            extractor.unselectTrack(index)
        }
        if (!samples) throw TagEditException("The file has no readable audio stream.")
        return digest.digest().lowerHex()
    } finally {
        extractor.release()
    }
}
