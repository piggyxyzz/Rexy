package com.rex.rexy.feature.library

import androidx.compose.foundation.background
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
import com.rex.rexy.ui.components.RexyFloatingButton
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rex.rexy.ui.navigation.LocalRexyBottomClearance
import com.rex.rexy.ui.player.RexyPlayPauseIcon

@Composable
internal fun LibraryDetailList(
    onBack: () -> Unit,
    state: LazyListState = rememberLazyListState(),
    listModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    Box(Modifier.fillMaxSize().background(colors.background).then(modifier)) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().then(listModifier),
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp, top = insets.calculateTopPadding() + 60.dp,
                bottom = LocalRexyBottomClearance.current + 12.dp
            ),
            content = content
        )
        val angle = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 180f else 0f
        RexyFloatingButton(
            onClick = onBack,
            modifier = Modifier.statusBarsPadding().displayCutoutPadding()
                .padding(start = 16.dp, top = 4.dp).semantics { contentDescription = "Back" }
        ) {
            LibraryGlyph("chevron", colors.onSurface, Modifier.size(20.dp).rotate(angle))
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
    compact: Boolean = false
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
        Button(onClick = onPlay, modifier = buttonSize, contentPadding = buttonPadding, colors = ButtonDefaults.buttonColors(containerColor = fill, contentColor = ink)) {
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
            modifier = buttonSize,
            contentPadding = buttonPadding,
            border = if (compact) null else ButtonDefaults.outlinedButtonBorder(enabled = true),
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
