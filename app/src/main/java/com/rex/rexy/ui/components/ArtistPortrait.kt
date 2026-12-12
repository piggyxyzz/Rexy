package com.rex.rexy.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.rex.rexy.data.artist.ArtistProfileRepository
import com.rex.rexy.data.artist.ArtistProfileRequest
import com.rex.rexy.data.artist.ArtistPortraitCredits
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.ui.player.RexyPlayerSheet

@Composable
internal fun ArtistPortrait(
    artist: String,
    songs: List<LocalSong>,
    iconSize: Dp,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    repository: ArtistProfileRepository = ArtistProfileRepository.get(LocalContext.current)
) {
    val context = LocalContext.current.applicationContext
    val request = remember(artist, songs) { ArtistProfileRequest.fromSongs(artist, songs) }
    val preference = remember(context) { RexySettings.observeDownloadArtistProfiles(context) }
    val enabled by preference.collectAsState(initial = RexySettings.downloadArtistProfiles(context))
    val generation by repository.cacheChanges.collectAsState()
    val cachedFallback = request.takeIf { it.musicBrainzArtistId != null }?.copy(musicBrainzArtistId = null)
    var portrait by remember(repository, request.cacheIdentity, generation) {
        mutableStateOf(repository.cached(request) ?: cachedFallback?.let(repository::cached))
    }
    var credits by remember(request, generation) { mutableStateOf<ArtistPortraitCredits?>(null) }

    LaunchedEffect(repository, request, enabled) {
        val epoch = repository.cacheChanges.value
        val cached = repository.load(request, allowNetwork = false)
            ?: cachedFallback?.let { repository.load(it, allowNetwork = false) }
        if (cached != null && repository.cacheChanges.value == epoch) portrait = cached

        if (!enabled || repository.cached(request) != null) return@LaunchedEffect
        com.rex.rexy.ui.awaitUiIdle()
        val loaded = repository.load(request)
        if (loaded != null && repository.cacheChanges.value == epoch) portrait = loaded
    }

    val current = portrait
    val gestures = if (current == null) Modifier else Modifier
        .semantics { contentDescription = "$artist portrait" }
        .combinedClickable(
            role = if (onClick == null) Role.Button else null,
            onClickLabel = if (onClick == null) "Photo credits" else "Open artist",
            onLongClickLabel = if (onClick == null) null else "Photo credits",
            onLongClick = onClick?.let { { credits = current.profile.portrait } },
            onClick = onClick ?: { credits = current.profile.portrait }
        )

    Box(modifier.then(gestures)) {
        key(artist) {
            Crossfade(current, animationSpec = tween(280), label = "Artist portrait") { displayed ->
                if (displayed == null) {
                    LocalSongArtwork(songs.first(), iconSize, Modifier.fillMaxSize())
                } else {
                    val image = remember(displayed.bitmap) { displayed.bitmap.asImageBitmap() }
                    Image(image, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
        }
    }

    credits?.let { ArtistCreditsSheet(artist, it, onDismiss = { credits = null }) }
}

@Composable
private fun ArtistCreditsSheet(artist: String, credits: ArtistPortraitCredits, onDismiss: () -> Unit) {
    val tint = rememberUpdatedState(MaterialTheme.colorScheme.surfaceContainerHigh)
    val links = LocalUriHandler.current
    RexyPlayerSheet(
        title = "Photo credits",
        panelTint = tint,
        onDismiss = onDismiss,
        actions = { close ->
            TextButton(onClick = { links.openUri(credits.sourceUrl) }) { Text("Wikimedia Commons") }
            TextButton(onClick = close) { Text("Done") }
        }
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(artist, style = MaterialTheme.typography.titleMedium)
            if (credits.author.isNotBlank()) Text(credits.author)
            if (credits.credit.isNotBlank() && credits.credit != credits.author) Text(credits.credit)
            if (credits.licenseUrl != null) {
                TextButton(onClick = { links.openUri(credits.licenseUrl) }) { Text(credits.license) }
            } else Text(credits.license)
            Text("Source: Wikimedia Commons. Cropped for display.")
        }
    }
}
