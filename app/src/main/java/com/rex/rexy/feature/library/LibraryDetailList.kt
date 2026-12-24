package com.rex.rexy.feature.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import com.rex.rexy.ui.components.RexyBackButton
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import com.rex.rexy.ui.navigation.RexyFloatingPage
import com.rex.rexy.ui.navigation.topScrollOffset
import com.rex.rexy.ui.player.RexyPlayPauseIcon

@Composable
internal fun LibraryDetailList(
    onBack: () -> Unit,
    state: LazyListState = rememberLazyListState(),
    listModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
    contentReady: Boolean = true,
    content: LazyListScope.() -> Unit
) {
    val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + 60.dp
    val clearance = LocalRexyBottomClearance.current
    val padding = remember(top, clearance) {
        object : PaddingValues by PaddingValues(start = 20.dp, end = 20.dp, top = top) {
            override fun calculateBottomPadding() = clearance.value + 12.dp
        }
    }
    RexyFloatingPage(
        scrollOffset = { if (contentReady) state.topScrollOffset() else 0 },
        modifier = modifier,
        header = { RexyBackButton(onClick = onBack) }
    ) {
        // A header-only layout must never consume the restored list position.
        if (contentReady || state.firstVisibleItemIndex == 0) {
            val listState = if (contentReady) state else {
                remember(state) { LazyListState(0, state.firstVisibleItemScrollOffset) }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().then(listModifier),
                contentPadding = padding,
                userScrollEnabled = contentReady,
                content = content
            )
        }
    }
}

@Composable
internal fun LibraryPageTitle(
    title: String, subtitle: String? = null, textAlign: TextAlign = TextAlign.Start,
    sorting: (@Composable () -> Unit)? = null
) {
    Text(
        title,
        style = MaterialTheme.typography.headlineLarge,
        textAlign = textAlign,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.semantics { heading() }
    )
    if (subtitle != null && sorting != null) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            Text(subtitle, Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            sorting()
        }
    } else if (subtitle != null) {
        Text(
            subtitle,
            modifier = Modifier.padding(top = 6.dp),
            textAlign = textAlign,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
internal fun LibraryPlaybackControls(
    active: Boolean,
    playing: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    compact: Boolean = false,
    enabled: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    val pausedAction = active && playing
    val fill by animateColorAsState(
        if (compact && !pausedAction) colors.surfaceContainerHigh else if (pausedAction) colors.secondaryContainer else colors.primaryContainer,
        label = "Collection playback surface"
    )
    val ink by animateColorAsState(
        if (compact && !pausedAction) colors.onSurface else if (pausedAction) colors.onSecondaryContainer else colors.onPrimaryContainer,
        label = "Collection playback content"
    )
    var shuffleRequest by remember { mutableIntStateOf(0) }
    val shuffleMotion = remember { Animatable(0f) }
    LaunchedEffect(shuffleRequest) {
        if (shuffleRequest > 0) {
            shuffleMotion.animateTo(1f, tween(100))
            shuffleMotion.animateTo(0f, tween(220))
        }
    }
    val buttonPadding = if (compact) PaddingValues(horizontal = 16.dp, vertical = 6.dp)
        else ButtonDefaults.ContentPadding
    val buttonSize = if (compact) Modifier.defaultMinSize(minHeight = 34.dp) else Modifier
    FlowRow(Modifier.padding(vertical = if (compact) 0.dp else 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onPlay, enabled = enabled, modifier = buttonSize, contentPadding = buttonPadding, colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink)) {
            RexyPlayPauseIcon(pausedAction, LocalContentColor.current, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Box(contentAlignment = Alignment.CenterStart) {
                Text("Resume", Modifier.clearAndSetSemantics {}.graphicsLayer { alpha = 0f })
                Crossfade(
                    if (pausedAction) "Pause" else if (active) "Resume" else "Play",
                    animationSpec = tween(150), label = "Collection playback label"
                ) { Text(it, maxLines = 1) }
            }
        }
        val shuffleFill = colors.secondaryContainer.copy(alpha = shuffleMotion.value)
        OutlinedButton(
            onClick = { shuffleRequest++; onShuffle() },
            enabled = enabled,
            modifier = buttonSize,
            contentPadding = buttonPadding,
            border = if (compact) null else ButtonDefaults.outlinedButtonBorder(enabled = enabled),
            colors = if (compact) ButtonDefaults.buttonColors(
                containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurface
            ) else ButtonDefaults.outlinedButtonColors(containerColor = shuffleFill)
        ) {
            Icon(
                androidx.compose.ui.res.painterResource(com.rex.rexy.R.drawable.rexy_collection_shuffle), null,
                Modifier.size(16.dp).graphicsLayer { rotationZ = -10f * shuffleMotion.value }
            )
            Spacer(Modifier.width(6.dp))
            Text("Shuffle")
        }
    }
}
