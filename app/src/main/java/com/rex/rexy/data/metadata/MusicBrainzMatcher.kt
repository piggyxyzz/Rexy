package com.rex.rexy.data.metadata

import com.rex.rexy.data.local.SongKey
import kotlin.math.abs

internal data class MusicBrainzRelease(
    val id: String,
    val title: String,
    val groupId: String?,
    val primaryType: String?,
    val secondaryTypes: Set<String>,
    val date: String?,
    val official: Boolean
)

internal data class MusicBrainzRecording(
    val id: String,
    val title: String,
    val artist: String,
    val artistIds: List<String>,
    val durationMs: Long,
    val firstReleaseDate: String?,
    val releases: List<MusicBrainzRelease>
)

internal fun matchMusicBrainz(
    query: MetadataQuery,
    recordings: List<MusicBrainzRecording>,
    onMiss: (String) -> Unit = {}
): MusicMetadata? {
    val title = SongKey.normalize(query.title)
    val artist = query.artist?.let(SongKey::normalize)
    val album = query.album?.let(SongKey::normalize)
    val tolerance = (query.durationMs / 100).coerceIn(1_200, 3_000)
    val titleMatches = recordings.distinctBy { it.id }.filter { SongKey.normalize(it.title) == title }
    val artistMatches = titleMatches.filter {
        it.artistIds.isNotEmpty() && (artist == null || SongKey.normalize(it.artist) == artist)
    }
    val candidates = artistMatches.mapNotNull { recording ->
        val distance = abs(query.durationMs - recording.durationMs)
        val albumMatch = album != null && recording.releases.any { it.official && SongKey.normalize(it.title) == album }
        if (distance > tolerance || (artist == null && (!albumMatch || distance > 1_200))) return@mapNotNull null
        MatchCandidate(recording, distance, albumMatch)
    }.sortedWith(compareByDescending<MatchCandidate> { it.albumMatch }.thenBy { it.distance })

    val winner = candidates.firstOrNull()
    if (winner == null) {
        onMiss(when {
            recordings.isEmpty() -> "no usable recordings"
            titleMatches.isEmpty() -> "no exact title match"
            artistMatches.isEmpty() -> "no exact artist credit"
            artist == null -> "insufficient album and duration evidence"
            else -> "duration outside tolerance"
        })
        return null
    }
    val runnerUp = candidates.getOrNull(1)
    if (runnerUp != null && winner.albumMatch == runnerUp.albumMatch &&
        (artist == null || runnerUp.distance - winner.distance < 1_500)
    ) {
        onMiss("multiple recordings with similar evidence")
        return null
    }

    return winner.recording.toMetadata(album)
}

internal fun MusicBrainzRecording.toMetadata(album: String?): MusicMetadata {
    val recording = this
    val release = selectRelease(recording.releases, album)
    return MusicMetadata(
        recording.id, recording.title, recording.artist, recording.artistIds,
        release?.title, release?.groupId, release?.id,
        if (release != null) release.year else releaseYear(recording.firstReleaseDate)
    )
}

internal fun MusicBrainzRecording.editChoices(album: String?): List<MusicMetadata> {
    val hint = album?.takeIf(::usefulAlbum)?.let(SongKey::normalize)
    val preferred = toMetadata(hint).takeIf { it.album != null } ?: toMetadata(null)
    val alternatives = releases.filter { it.official && usefulAlbum(it.title) }
        .groupBy { SongKey.normalize(it.title) }.values.mapNotNull { editions ->
            val groups = editions.map { it.groupId ?: it.id }.distinct()
            if (groups.size != 1) return@mapNotNull null
            val release = editions.first()
            MusicMetadata(id, title, artist, artistIds, release.title, release.groupId,
                editions.distinctBy { it.id }.singleOrNull()?.id, editions.mapNotNull { releaseYear(it.date) }.minOrNull())
        }
    return (listOf(preferred) + alternatives).distinctBy { it.album?.let(SongKey::normalize) }.take(5)
}

private data class MatchCandidate(val recording: MusicBrainzRecording, val distance: Long, val albumMatch: Boolean)
private data class ReleaseMatch(val title: String, val groupId: String?, val id: String?, val year: Int?)

private fun selectRelease(releases: List<MusicBrainzRelease>, album: String?): ReleaseMatch? {
    val official = releases.filter { it.official && usefulAlbum(it.title) }
    val exact = album?.let { value -> official.filter { SongKey.normalize(it.title) == value } }.orEmpty()
    val candidates = if (album != null) exact else {
        val originals = official.filter { it.groupId != null && it.secondaryTypes.isEmpty() }
        originals.filter { it.primaryType == "Album" }.ifEmpty {
            originals.filter { it.primaryType == "Single" || it.primaryType == "EP" }
        }
    }
    if (candidates.isEmpty()) return null
    val groups = candidates.map { it.groupId ?: it.id }.distinct()
    if (groups.size != 1) return null
    val titles = candidates.distinctBy { SongKey.normalize(it.title) }
    if (titles.size != 1) return null
    return ReleaseMatch(
        titles.single().title,
        candidates.first().groupId,
        candidates.distinctBy { it.id }.singleOrNull()?.id,
        candidates.mapNotNull { releaseYear(it.date) }.minOrNull()
    )
}

private fun releaseYear(date: String?): Int? =
    date?.take(4)?.takeIf { it.length == 4 }?.toIntOrNull()?.takeIf { it in 1000..2200 }
