package com.rex.rexy.data.local

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.provider.MediaStore.MediaColumns
import android.text.format.DateUtils
import android.text.format.Formatter
import com.rex.rexy.data.metadata.knownTag
import com.rex.rexy.data.metadata.usefulAlbum
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal suspend fun readSongInformation(context: Context, song: LocalSong) = withContext(Dispatchers.IO) {
    val fields = linkedMapOf<String, String>()
    fun field(label: String, value: String?) {
        if (!value.isNullOrBlank()) fields[label] = value
    }
    field("Title", song.displayTitle.takeIf { knownTag(it, "unknown title") })
    field("Artist", song.displayArtist.takeIf { knownTag(it, "unknown artist") })
    field("Album", song.displayAlbum.takeIf(::usefulAlbum))
    var duration = song.durationMs
    var bitrate: Long? = null
    var rate: Long? = null
    var format: String? = null
    var location: String? = null
    var size: Long? = null
    if (song.uri.scheme == "file") {
        song.uri.path?.let { path ->
            val file = java.io.File(path)
            field("File name", file.name)
            location = path
            size = file.length()
        }
    }
    try {
        val columns = arrayOf(MediaColumns.DISPLAY_NAME, MediaColumns.MIME_TYPE, MediaColumns.SIZE, MediaColumns.DATA)
        context.contentResolver.query(song.uri, columns, null, null, null)?.use {
            if (it.moveToFirst()) {
                field("File name", it.getString(0))
                format = it.getString(1)
                size = it.getLong(2)
                location = it.getString(3)
            }
        }
    } catch (_: Exception) { /* A removed file may still have playback metadata. */ }
    try {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, song.uri)
            fun tag(key: Int) = reader.extractMetadata(key)?.takeIf { it.isNotBlank() }
            field("Title", tag(MediaMetadataRetriever.METADATA_KEY_TITLE))
            field("Artist", tag(MediaMetadataRetriever.METADATA_KEY_ARTIST))
            field("Album", tag(MediaMetadataRetriever.METADATA_KEY_ALBUM))
            field("Album artist", tag(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST))
            field("Composer", tag(MediaMetadataRetriever.METADATA_KEY_COMPOSER))
            field("Genre", tag(MediaMetadataRetriever.METADATA_KEY_GENRE))
            field("Year", tag(MediaMetadataRetriever.METADATA_KEY_YEAR))
            field("Track", tag(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER))
            format = tag(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: format
            duration = tag(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 } ?: duration
            bitrate = tag(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
        } finally { reader.release() }
    } catch (_: Exception) { /* Some containers only expose track information. */ }
    try {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, song.uri, null)
            for (index in 0 until extractor.trackCount) {
                val track = extractor.getTrackFormat(index)
                val mime = track.getString(MediaFormat.KEY_MIME) ?: continue
                if (!mime.startsWith("audio/")) continue
                if (format == null) format = mime
                else if (audioFormatLabel(format) != audioFormatLabel(mime)) field("Audio track", audioFormatLabel(mime))
                if (track.containsKey(MediaFormat.KEY_SAMPLE_RATE)) rate = track.getInteger(MediaFormat.KEY_SAMPLE_RATE).toLong()
                if (track.containsKey(MediaFormat.KEY_BIT_RATE)) bitrate = track.getInteger(MediaFormat.KEY_BIT_RATE).toLong().takeIf { it > 0 } ?: bitrate
                break
            }
        } finally { extractor.release() }
    } catch (_: Exception) { /* Keep the readable tags. */ }
    field("Audio format", audioFormatLabel(format))
    field("Bitrate", bitrate?.takeIf { it > 0 }?.let { "${formatAudioUnit(it, 0)} kbps" })
    field("Sample rate", rate?.takeIf { it > 0 }?.let { "${formatAudioUnit(it, 3)} kHz" })
    field("Duration", duration.takeIf { it > 0 }?.let { DateUtils.formatElapsedTime(it / 1000) })
    field("File size", size?.takeIf { it > 0 }?.let { Formatter.formatFileSize(context, it) })
    field("Storage location", location)
    fields.toList()
}


private fun formatAudioUnit(value: Long, precision: Int): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = precision }.format(value / 1000.0)

private fun audioFormatLabel(mime: String?): String? = when (mime?.lowercase(java.util.Locale.ROOT)) {
    "audio/mpeg", "audio/mp3" -> "MP3"
    "audio/flac", "audio/x-flac" -> "FLAC"
    "audio/mp4", "audio/m4a", "audio/x-m4a", "video/mp4" -> "M4A"
    "audio/mp4a-latm", "audio/aac", "audio/aac-adts" -> "AAC"
    "audio/alac" -> "ALAC"
    "audio/ogg", "application/ogg" -> "Ogg"
    "audio/vorbis" -> "Vorbis"
    "audio/opus" -> "Opus"
    "audio/wav", "audio/x-wav", "audio/wave" -> "WAV"
    "audio/raw" -> "PCM"
    "audio/aiff", "audio/x-aiff" -> "AIFF"
    "audio/amr", "audio/3gpp" -> "AMR"
    else -> mime
}
