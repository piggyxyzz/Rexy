package com.rex.rexy.ui.player

import android.os.SystemClock
import android.util.Log
import com.rex.rexy.ui.theme.floatingSurface
import com.rex.rexy.ui.theme.floatingEdge
import com.rex.rexy.ui.theme.isLight
import com.rex.rexy.ui.theme.onAtmosphereVariant

import com.rex.rexy.ui.navigation.RexyBottomChrome
import com.rex.rexy.R
import com.rex.rexy.ui.theme.RexyIndication
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.rotate
import androidx.compose.material3.Icon
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.indication
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rex.rexy.data.local.FavoritesStore
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.SongMemoryStore
import com.rex.rexy.playback.PlaybackUiState
import com.rex.rexy.playback.RexySleepTimer
import com.rex.rexy.playback.RexyManualFade
import com.rex.rexy.playback.nextHoldFadesIn
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.theme.RexyFontFamily
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.abs
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.unit.lerp as lerpDp
import androidx.compose.animation.core.LinearEasing
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import kotlin.math.roundToInt

private const val MEMORY_DROP_COOLDOWN_MS = 750L

@Composable
fun RexyPlayerHost(
    librarySong: LocalSong?,
    library: List<LocalSong>,
    onOpenGroup: (String, String) -> Unit,
    state: PlaybackUiState,
    playbackPosition: State<Long>,
    openRequest: Int,
    onTogglePlayback: () -> Unit,
    onSeek: (Long) -> Unit,
    onReliveMoment: (LocalSong, Long) -> Unit,
    readLyricPosition: (LocalSong) -> Long?,
    onSkipPrevious: () -> Int?,
    onSkipNext: () -> Int?,
    onQueueTrackSelected: (Int) -> Boolean,
    onQueueTrackMoved: (Int, Int) -> Boolean,
    onDetailedProgressChanged: (Boolean) -> Unit,
    bottomBarVisible: Boolean = true,
    miniPlayerOffset: () -> Dp = { RexyBottomChrome.miniPlayerOffset(bottomBarVisible) },
    interactive: Boolean = true,
    onTagsSaved: (LocalSong) -> Unit = {},
    onFadePlayback: (() -> Unit)? = null,
    onFadeHoldStart: (() -> Long?)? = null,
    onFadeHoldEnd: ((Long) -> Unit)? = null,
    modifier: Modifier = Modifier,
    hideCompact: Boolean = false,
    onStartMemoryRadio: (() -> Unit)? = null,
    onExitMemoryRadio: (() -> Unit)? = null
) {
    val segment = state.memorySegment
    val songPosition = remember(segment, playbackPosition) {
        if (segment == null) playbackPosition else androidx.compose.runtime.derivedStateOf {
            segment.songPosition(playbackPosition.value)
        }
    }
    val song = librarySong ?: state.song ?: return
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var playlistSong by remember { mutableStateOf<LocalSong?>(null) }
    var informationSong by remember { mutableStateOf<LocalSong?>(null) }
    var memoriesRequest by remember { mutableStateOf<SongMemoriesRequest?>(null) }
    var showRexyConnect by remember { mutableStateOf(false) }
    val artworkAccent = rememberArtworkAccent(song)
    val panelTintTarget = remember(colors.surface, colors.onSurfaceVariant, artworkAccent) {
        artworkPanelTint(colors.surface, colors.onSurfaceVariant, artworkAccent)
    }
    val panelTint = key(colors.surface) {
        animateColorAsState(
            targetValue = panelTintTarget,
            animationSpec = tween(900),
            label = "Artwork panel tint"
        )
    }
    val favoriteUris by FavoritesStore.favoriteUris.collectAsState()
    val isFavorite = song.uri in favoriteUris

    var expanded by rememberSaveable {
        mutableStateOf(false)
    }

    var expansion by remember { mutableFloatStateOf(if (expanded) 1f else 0f) }
    var expansionVelocity by remember { mutableFloatStateOf(0f) }
    var expansionJob by remember { mutableStateOf<Job?>(null) }
    var isExpansionDragging by remember { mutableStateOf(false) }

    val fadePhase by remember {
        RexyManualFade.state.map { it.phase }.distinctUntilChanged()
    }.collectAsState(initial = RexyManualFade.state.value.phase)
    val sleepTimer by RexySleepTimer.state.collectAsState()
    var showSleepTimer by remember { mutableStateOf(false) }
    var sleepTimerButtonBounds by remember { mutableStateOf<Rect?>(null) }
    val timerHighlight = animateFloatAsState(
        targetValue = if (sleepTimer.active) 1f else 0f,
        animationSpec = tween(220),
        label = "Sleep timer indicator"
    )

    var showQueue by rememberSaveable {
        mutableStateOf(false)
    }

    var showLyrics by rememberSaveable {
        mutableStateOf(false)
    }

    val scope = rememberCoroutineScope()
    var renderedLyrics by remember { mutableFloatStateOf(if (showLyrics) 1f else 0f) }
    var lyricsVelocity by remember { mutableFloatStateOf(0f) }
    var lyricsJob by remember { mutableStateOf<Job?>(null) }
    var isLyricsDragging by remember { mutableStateOf(false) }

    fun animateLyrics(open: Boolean, releaseVelocity: Float? = null) {
        val wasInMotion = lyricsJob?.isActive == true
        lyricsJob?.cancel()
        isLyricsDragging = false
        showLyrics = open
        val endpoint = if (open) 1f else 0f
        val springSettle = releaseVelocity != null || wasInMotion
        lyricsJob = scope.launch {
            if (renderedLyrics != endpoint) {
                animate(
                    initialValue = renderedLyrics,
                    targetValue = endpoint,
                    initialVelocity = releaseVelocity ?: lyricsVelocity,
                    animationSpec = if (springSettle) {
                        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 200f)
                    } else tween(300)
                ) { value, speed ->
                    renderedLyrics = value.coerceIn(0f, 1f)
                    lyricsVelocity = if (value == renderedLyrics) speed else 0f
                }
            }
            renderedLyrics = endpoint
            lyricsVelocity = 0f
        }
    }

    val haptic = LocalHapticFeedback.current

    val trackMotion = remember(scope) { PlayerTrackMotion(song, scope) }
    var fingerX by remember { mutableFloatStateOf(0f) }

    fun skipTrack(direction: Int, fromArtwork: Boolean = false) {
        if (direction > 0 && !state.hasNext || direction < 0 && !state.hasPrevious) {
            trackMotion.returnToCenter()
            return
        }
        val destination = if (direction > 0) onSkipNext() else onSkipPrevious()
        if (destination == null) {
            trackMotion.returnToCenter()
        } else {
            trackMotion.expectTrack(destination, direction)
            if (fromArtwork) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    // Keep fast progress during expansion, collapse, and the lyrics view.
    val needsDetailedProgress = expanded || expansion > 0f

    LaunchedEffect(needsDetailedProgress, onDetailedProgressChanged) {
        onDetailedProgressChanged(needsDetailedProgress)
    }

    DisposableEffect(onDetailedProgressChanged) {
        onDispose { onDetailedProgressChanged(false) }
    }

    val lyricsProgress = renderedLyrics * expansion

    // One shared transition for the player and queue.
    var queueProgress by remember { mutableFloatStateOf(if (showQueue) 1f else 0f) }
    var queueVelocity by remember { mutableFloatStateOf(0f) }
    var queueMotionJob by remember { mutableStateOf<Job?>(null) }
    var queueButtonBounds by remember { mutableStateOf<Rect?>(null) }

    val queueActive = showQueue || queueProgress > 0f
    fun canUseExpandedControls() = PlayerGesturePolicy.expandedControlsEnabled(
        expanded, expansion, isExpansionDragging, !interactive || showQueue || queueProgress > 0f || showSleepTimer
    )
    val expandedControlsEnabled = canUseExpandedControls()
    val lyricsInteractive = expandedControlsEnabled && showLyrics && !isLyricsDragging && renderedLyrics >= 0.98f
    val queueProgressProvider = remember { { queueProgress } }
    val visiblePlayerDetail = 1f - queueProgress

    val memoryFeedback = remember { SnackbarHostState() }
    var memoryFeedbackJob by remember { mutableStateOf<Job?>(null) }
    var savingMemoryDrop by remember { mutableStateOf(false) }
    var lastDropSong by remember { mutableStateOf<LocalSong?>(null) }
    var lastDropAt by remember { mutableStateOf(0L) }

    fun showMemoryFeedback(message: String, noteRequest: SongMemoriesRequest? = null) {
        memoryFeedbackJob?.cancel()
        memoryFeedbackJob = scope.launch {
            val result = memoryFeedback.showSnackbar(
                message = message,
                actionLabel = noteRequest?.let { "Add note" },
                duration = if (noteRequest == null) SnackbarDuration.Short else SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) memoriesRequest = noteRequest
        }
    }

    fun dropMemory() {
        if (savingMemoryDrop || !canUseExpandedControls() || showLyrics) return
        val capturedSong = song
        if (SystemClock.elapsedRealtime() - lastDropAt < MEMORY_DROP_COOLDOWN_MS &&
            lastDropSong?.let { it.uri == capturedSong.uri && it.stableKey == capturedSong.stableKey } == true
        ) return

        val capturedPosition = readLyricPosition(capturedSong)
        if (capturedPosition == null) {
            showMemoryFeedback("Playback position is unavailable. Try again in a moment.")
            return
        }

        savingMemoryDrop = true
        scope.launch {
            try {
                val local = SongMemoryStore.resolve(context, capturedSong)?.takeIf {
                    capturedSong.persistentKey == null || it.stableKey == capturedSong.stableKey
                }
                if (local == null) {
                    showMemoryFeedback("This song is unavailable in your library.")
                } else {
                    val entry = SongMemoryStore.add(context, local, "", capturedPosition)
                    lastDropSong = capturedSong
                    lastDropAt = SystemClock.elapsedRealtime()
                    haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                    showMemoryFeedback("Moment saved", SongMemoriesRequest(local, savedMoment = entry))
                }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                Log.w("RexyMemories", "Could not save Memory Drop", failure)
                showMemoryFeedback("Could not save moment. Try again.")
            } finally {
                savingMemoryDrop = false
            }
        }
    }

    fun animateQueue(open: Boolean, velocity: Float = queueVelocity) {
        if (open && (showLyrics || isLyricsDragging || renderedLyrics > 0f)) animateLyrics(false)
        queueMotionJob?.cancel()
        showQueue = open
        val endpoint = if (open) 1f else 0f

        queueMotionJob = scope.launch {
            if (queueProgress != endpoint) {
                animate(
                    initialValue = queueProgress,
                    targetValue = endpoint,
                    initialVelocity = velocity,
                    animationSpec = if (open) RexySheetOpenSpring else RexySheetSettleSpring
                ) { value, speed ->
                    queueProgress = value.coerceIn(0f, 1f)
                    queueVelocity = if (value == queueProgress) speed else 0f
                }
            }
            queueProgress = endpoint
            queueVelocity = 0f
        }
    }

    fun grabQueue() {
        queueMotionJob?.cancel()
        queueVelocity = 0f
        showQueue = true
    }

    fun dragQueueBy(deltaPx: Float, travelPx: Float): Float {
        if (!showQueue) return 0f
        queueMotionJob?.cancel()
        queueVelocity = 0f
        val previous = queueProgress
        queueProgress = (previous - deltaPx / travelPx).coerceIn(0f, 1f)
        return (previous - queueProgress) * travelPx
    }

    val expansionSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow
    )

    fun animateExpansion(target: Boolean, velocity: Float = expansionVelocity) {
        expansionJob?.cancel()
        isExpansionDragging = false
        if (!target) {
            showSleepTimer = false
            queueMotionJob?.cancel()
            showQueue = false
            queueProgress = 0f
            queueVelocity = 0f
        }
        expanded = target
        val endpoint = if (target) 1f else 0f

        expansionJob = scope.launch {
            if (expansion != endpoint) {
                animate(
                    initialValue = expansion,
                    targetValue = endpoint,
                    initialVelocity = velocity,
                    animationSpec = expansionSpring
                ) { value, speed ->
                    expansion = value.coerceIn(0f, 1f)
                    expansionVelocity = if (value == expansion) speed else 0f
                }
            }
            expansion = endpoint
            expansionVelocity = 0f
            // Keep lyrics attached to the artwork if a collapse is interrupted.
            if (!target) {
                lyricsJob?.cancel()
                isLyricsDragging = false
                showLyrics = false
                renderedLyrics = 0f
                lyricsVelocity = 0f
            }
        }
    }

    LaunchedEffect(openRequest) {
        if (openRequest > 0) {
            animateExpansion(true)
        }
    }

    fun currentBackAction() = PlayerGesturePolicy.backAction(
        expanded, isExpansionDragging, expansion, showQueue, queueProgress,
        showLyrics, isLyricsDragging, renderedLyrics
    )
    BackHandler(enabled = interactive && currentBackAction() != null && !showSleepTimer) {
        when (currentBackAction()) {
            PlayerBackAction.CloseQueue -> animateQueue(false)
            PlayerBackAction.CloseLyrics -> animateLyrics(false)
            PlayerBackAction.Collapse -> animateExpansion(false)
            PlayerBackAction.Wait, null -> Unit
        }
    }

    var previewPositionMs by remember(song.uri, segment?.memoryId) {
        mutableStateOf<Long?>(null)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val screenWidth = maxWidth
        val screenHeight = maxHeight

        val topInset = WindowInsets.statusBars
            .asPaddingValues()
            .calculateTopPadding()

        val bottomInset = WindowInsets.navigationBars
            .asPaddingValues()
            .calculateBottomPadding()

        val density = LocalDensity.current

        val dragDistancePx = with(density) {
            (screenHeight - bottomInset - RexyBottomChrome.miniPlayerOffset(bottomBarVisible) - RexyBottomChrome.miniPlayerHeight)
                .coerceAtLeast(200.dp)
                .toPx()
        }

        val swipeThresholdPx = with(density) {
            80.dp.toPx()
        }

        val horizontalThresholdPx = with(density) {
            68.dp.toPx()
        }

        val maxHorizontalDragPx = with(density) {
            105.dp.toPx()
        }

        val trackTravelPx = with(density) {
            lerpDp(12.dp, 56.dp, expansion * (1f - lyricsProgress) * visiblePlayerDetail).roundToPx()
        }

        LaunchedEffect(song, state.currentIndex) {
            trackMotion.show(song, state.currentIndex, trackTravelPx.toFloat())
        }

        // Mini-player and full player share one surface.
        val compactWidth = screenWidth - 40.dp

        val playerWidth = lerpDp(
            compactWidth,
            screenWidth,
            expansion
        )

        val playerHeight = lerpDp(
            RexyBottomChrome.miniPlayerHeight,
            screenHeight,
            expansion
        )

        val miniBottom = bottomInset + miniPlayerOffset()
        val playerBottom = lerpDp(miniBottom, 0.dp, expansion)

        val cornerRadius = lerpDp(
            34.dp,
            0.dp,
            expansion
        )

        val availableArtworkHeight = (
                screenHeight - topInset - bottomInset - 424.dp
                ).coerceAtLeast(96.dp)

        val fullArtworkSize = (screenWidth - 56.dp)
            .coerceAtMost(screenHeight * 0.38f)
            .coerceAtMost(availableArtworkHeight)
            .coerceAtLeast(96.dp)

        val fullArtworkTop = topInset + 62.dp
        val lyricsArtworkX = 28.dp
        val lyricsArtworkTop = topInset + 50.dp
        val lyricsArtworkSize = 56.dp
        val fullTitleTop =
            fullArtworkTop + fullArtworkSize + 24.dp

        val fullProgressTop = (fullTitleTop + 90.dp)
            .coerceAtMost(screenHeight - 142.dp)

        val fullButtonTop = (fullProgressTop + 58.dp)
            .coerceAtMost(
                screenHeight - bottomInset - 190.dp
            )

        val gestureConfig = with(density) {
            val width = screenWidth.toPx()
            val inset = topInset.toPx()
            val artworkSize = fullArtworkSize.toPx()
            val artworkLeft = (width - artworkSize) / 2f
            val artworkTop = fullArtworkTop.toPx()
            PlayerGestureConfig(
                queueActive = !interactive || queueActive || showSleepTimer,
                expanded = expanded,
                lyricsOpen = showLyrics,
                songIdentity = song.uri.toString(),
                artworkBounds = Rect(artworkLeft, artworkTop,
                    artworkLeft + artworkSize, artworkTop + artworkSize),
                lyricsArtworkBounds = Rect(
                    lyricsArtworkX.toPx(), lyricsArtworkTop.toPx(),
                    (lyricsArtworkX + lyricsArtworkSize).toPx(), (lyricsArtworkTop + lyricsArtworkSize).toPx()
                ),
                grabberBounds = Rect(width / 2f - 52.dp.toPx(), inset,
                    width / 2f + 52.dp.toPx(), inset + 43.dp.toPx()),
                expansionTravel = dragDistancePx,
                expansionThreshold = swipeThresholdPx,
                trackThreshold = horizontalThresholdPx,
                trackLimit = maxHorizontalDragPx,
                lyricsTravel = 260.dp.toPx(),
                lyricsThreshold = 110.dp.toPx()
            )
        }

        if (!hideCompact || expansion > 0f) Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = playerBottom)
                .width(playerWidth)
                .height(playerHeight)
                .hideFromAccessibilityUnless(interactive)
                .playerGestures(
                    config = gestureConfig,
                    callbacks = PlayerGestureCallbacks(
                        expansionInMotion = { expansion < 1f && expansionJob?.isActive == true },
                        readyForExpandedGesture = { expansion >= 0.98f },
                        lyricsInMotion = { lyricsJob?.isActive == true },
                        renderedLyricsProgress = { renderedLyrics },
                        onExpansionStart = {
                            expansionJob?.cancel()
                            expansionVelocity = 0f
                            isExpansionDragging = true
                            expansion
                        },
                        onExpansionChange = { if (isExpansionDragging) expansion = it },
                        onExpansionEnd = { target, completed, velocity ->
                            if (isExpansionDragging) {
                                animateExpansion(if (completed) target else expanded, velocity)
                            }
                        },
                        trackArtworkOffset = { trackMotion.artworkOffset },
                        onTrackStart = { full, x ->
                            if (!full) fingerX = x
                            trackMotion.grab(full)
                        },
                        onTrackChange = { full, distance, x ->
                            if (!full) fingerX = x
                            trackMotion.drag(full, distance)
                        },
                        onTrackEnd = { full, direction, velocity ->
                            if (trackMotion.release(full, velocity, maxHorizontalDragPx)) {
                                when (direction) {
                                    PlayerTrackDirection.Next -> skipTrack(1, fromArtwork = full)
                                    PlayerTrackDirection.Previous -> skipTrack(-1, fromArtwork = full)
                                    null -> trackMotion.returnToCenter()
                                }
                            }
                        },
                        onLyricsStart = {
                            lyricsJob?.cancel()
                            lyricsVelocity = 0f
                            isLyricsDragging = true
                            renderedLyrics
                        },
                        onLyricsChange = { if (isLyricsDragging) renderedLyrics = it },
                        onLyricsEnd = { open, velocity ->
                            if (isLyricsDragging) {
                                if (open && !showLyrics) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                animateLyrics(open, velocity)
                            }
                        }
                    )
                ),
            shape = RoundedCornerShape(cornerRadius),
            color = lerpColor(
                colors.floatingSurface,
                colors.background,
                expansion
            ),
            border = BorderStroke(
                1.dp,
                colors.floatingEdge.copy(
                    alpha = colors.floatingEdge.alpha * (1f - expansion)
                )
            ),
            shadowElevation = RexyBottomChrome.miniPlayerShadow(colors) * (1f - expansion)
        ) {
            // Restore normal Surface child constraints. The previous full-screen
            // measurement workaround was introduced during profiling experiments
            // and made the compact-to-expanded transition more expensive.
            val miniPlayerInteraction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .indication(miniPlayerInteraction, RexyIndication)
                    .clickable(
                        enabled = interactive && !expanded,
                        interactionSource = miniPlayerInteraction,
                        indication = null
                    ) {
                        animateExpansion(true)
                    }
            ) {

                ArtworkAtmosphere(
                    accent = artworkAccent,
                    expansion = expansion * (1f - queueProgress * 0.75f),
                    modifier = Modifier.fillMaxSize()
                )

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val swipeGlowStrength = (abs(trackMotion.compactPull) / maxHorizontalDragPx).coerceIn(0f, 1f)
                            if (swipeGlowStrength > 0f) {
                                drawRect(
                                    brush = Brush.radialGradient(
                                        0f to colors.onSurface.copy(
                                            alpha = 0.11f * swipeGlowStrength
                                        ),
                                        1f to Color.Transparent,
                                        center = Offset(
                                            x = fingerX.coerceIn(0f, size.width),
                                            y = size.height / 2f
                                        ),
                                        radius = 120.dp.toPx()
                                    )
                                )
                            }
                        }
                )

                val artworkSize = lerpDp(
                    lerpDp(
                        lerpDp(44.dp, fullArtworkSize, expansion),
                        lyricsArtworkSize,
                        lyricsProgress
                    ),
                    48.dp,
                    queueProgress
                )

                val artworkX = lerpDp(
                    lerpDp(
                        lerpDp(
                            12.dp,
                            (screenWidth - fullArtworkSize) / 2,
                            expansion
                        ),
                        lyricsArtworkX,
                        lyricsProgress
                    ),
                    24.dp,
                    queueProgress
                )

                val artworkY = lerpDp(
                    lerpDp(
                        lerpDp(12.dp, fullArtworkTop, expansion),
                        lyricsArtworkTop,
                        lyricsProgress
                    ),
                    topInset + 36.dp,
                    queueProgress
                )

                val playingArtworkScale by animateFloatAsState(
                    targetValue = if (state.isPlaying) 1f else 0.97f,
                    animationSpec = tween(durationMillis = 320),
                    label = "Artwork playback scale"
                )

                // Keep the mini-player at its original size.
                val artworkScale = 1f +
                        (playingArtworkScale - 1f) * expansion * visiblePlayerDetail

                val artworkGeometryScale =
                    (artworkSize / fullArtworkSize)
                        .coerceAtLeast(0.01f)

                val artworkCornerRadius = lerpDp(
                    lerpDp(
                        lerpDp(10.dp, 22.dp, expansion),
                        10.dp,
                        lyricsProgress
                    ),
                    10.dp,
                    queueProgress
                )

                val artworkShape = RoundedCornerShape(
                    artworkCornerRadius / artworkGeometryScale
                )

                Box(
                    modifier = Modifier
                        .offset(x = artworkX, y = artworkY)
                        .size(artworkSize)
                        .then(
                            if (expandedControlsEnabled && showLyrics) {
                                Modifier
                                    .semantics {
                                        contentDescription = "Close lyrics"
                                    }
                                    .clickable(
                                        interactionSource = null,
                                        indication = RexyIndication
                                    ) {
                                        if (canUseExpandedControls() && showLyrics) {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            animateLyrics(false)
                                        }
                                    }
                            } else {
                                Modifier
                            }
                        )
                        .layout { measurable, constraints ->
                            val baseSize = fullArtworkSize
                                .roundToPx()
                                .coerceAtLeast(1)

                            val placeable = measurable.measure(
                                Constraints.fixed(baseSize, baseSize)
                            )

                            val width = artworkSize.roundToPx()
                                .coerceIn(
                                    constraints.minWidth,
                                    constraints.maxWidth
                                )

                            val height = artworkSize.roundToPx()
                                .coerceIn(
                                    constraints.minHeight,
                                    constraints.maxHeight
                                )

                            layout(width, height) {
                                placeable.place(0, 0)
                            }
                        }
                        .graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0f)

                            val visualScale =
                                artworkGeometryScale * artworkScale

                            val centerCorrection =
                                artworkSize.toPx() *
                                        (1f - artworkScale) / 2f

                            translationX = centerCorrection
                            translationY = centerCorrection
                            scaleX = visualScale
                            scaleY = visualScale
                        }
                ) {
                    TrackLayers(
                        layers = trackMotion.layers,
                        song = song,
                        modifier = Modifier.fillMaxSize(),
                        layerModifier = { layer ->
                            Modifier.fillMaxSize().graphicsLayer {
                                translationX = layer.position / (artworkGeometryScale * artworkScale)
                                alpha = layer.opacity
                                shape = artworkShape
                                clip = true
                                // The floating player owns the compact shadow. A full cover can lift above its surface.
                                shadowElevation = 18.dp.toPx() * expansion * (1f - lyricsProgress) * visiblePlayerDetail
                                ambientShadowColor = Color.Black.copy(alpha = 0.42f)
                                spotShadowColor = Color.Black.copy(alpha = 0.56f)
                            }
                        }
                    ) { displayedSong ->
                        LocalSongArtwork(
                            song = displayedSong,
                            iconSize = lerpDp(23.dp, 72.dp, expansion) / artworkGeometryScale,
                            modifier = Modifier.fillMaxSize(),
                            animateArtwork = false,
                            requestPixels = with(density) {
                                val target = if (expanded || isExpansionDragging || expansion > 0f) fullArtworkSize else 44.dp
                                target.roundToPx()
                            }
                        )
                    }
                }

                val titleX = lerpDp(
                    lerpDp(
                        lerpDp(68.dp, 28.dp, expansion),
                        100.dp,
                        lyricsProgress
                    ),
                    84.dp,
                    queueProgress
                )

                val titleY = lerpDp(
                    lerpDp(
                        lerpDp(16.dp, fullTitleTop, expansion),
                        topInset + 59.dp,
                        lyricsProgress
                    ),
                    topInset + 39.dp,
                    queueProgress
                )

                // A stable text layout: render the two labels at their final font
                // sizes, then scale the drawing instead of re-shaping text every
                // time the player animation advances.  The title layout width is
                // fixed too, so changing expansion does not force text remeasure.
                val stableTitleWidth = (screenWidth - 116.dp).coerceAtLeast(100.dp)
                val textExpansion =
                    expansion *
                            visiblePlayerDetail *
                            (1f - lyricsProgress * 0.55f)

                TrackLayers(
                    layers = trackMotion.layers,
                    song = song,
                    modifier = Modifier
                        .offset(x = titleX, y = titleY)
                        .width(
                            lerpDp(
                                stableTitleWidth,
                                (screenWidth - 196.dp).coerceAtLeast(80.dp),
                                lyricsProgress
                            )
                        )
                ) { displayedSong ->
                    Column(
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = displayedSong.displayTitle,
                            fontSize = 22.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = RexyFontFamily,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                transformOrigin = TransformOrigin(0f, 0f)
                                val sizeScale = (14f + 8f * textExpansion) / 22f
                                scaleX = sizeScale
                                scaleY = sizeScale
                            }
                        )

                        Text(
                            text = displayedSong.displayArtist,
                            fontSize = 14.sp,
                            lineHeight = 24.sp,
                            fontFamily = RexyFontFamily,
                            color = if (colors.isLight && lyricsProgress > 0f) {
                                lerpColor(colors.onSurfaceVariant, colors.onAtmosphereVariant, lyricsProgress)
                            } else colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                transformOrigin = TransformOrigin(0f, 0f)
                                val sizeScale = (12f + 2f * textExpansion) / 14f
                                scaleX = sizeScale
                                scaleY = sizeScale
                                translationY = (-6f * (1f - textExpansion)).sp.toPx()
                            }
                        )
                    }
                }

                val favoriteAlpha = ((expansion - 0.82f) / 0.18f)
                    .coerceIn(0f, 1f) *
                        visiblePlayerDetail *
                        (1f - lyricsProgress)
                RexyFavoriteButton(
                    isFavorite = isFavorite,
                    onToggle = { FavoritesStore.toggle(context, song) },
                    enabled = expandedControlsEnabled &&
                            !showLyrics &&
                            lyricsProgress < 0.01f,
                    modifier = Modifier
                        .offset(x = screenWidth - 76.dp, y = fullTitleTop + 2.dp)
                        .size(48.dp)
                        .hideFromAccessibilityUnless(expandedControlsEnabled && favoriteAlpha > 0f)
                        .graphicsLayer { alpha = favoriteAlpha }
                )

                if (lyricsProgress > 0f && !queueActive) {
                    val lyricsTop = topInset + 50.dp

                    val lyricsHeight = (
                            fullProgressTop - lyricsTop - 28.dp
                            ).coerceAtLeast(0.dp)

                    RexyLyrics(
                        song = song,
                        panelTint = panelTint,
                        playbackPosition = songPosition,
                        isOpen = showLyrics && expanded,
                        memoryNote = segment?.note,
                        durationMs = if (segment == null) state.durationMs else state.song?.durationMs ?: song.durationMs,
                        onSeek = { onSeek(segment?.segmentPosition(it) ?: it) },
                        isPlaying = state.isPlaying,
                        onTogglePlayback = onTogglePlayback,
                        readPosition = { readLyricPosition(song) },
                        onSaveMoment = { selection ->
                            memoriesRequest = SongMemoriesRequest(song, moment = selection)
                        },
                        modifier = Modifier
                            .offset(
                                x = 28.dp,
                                y = lyricsTop
                            )
                            .width(screenWidth - 56.dp)
                            .height(lyricsHeight)
                            .hideFromAccessibilityUnless(lyricsInteractive)
                            .then(
                                if (lyricsInteractive) Modifier else Modifier.pointerInput(Unit) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial).consume()
                                    }
                                }
                            )
                            .graphicsLayer {
                                alpha = lyricsProgress
                                clip = true
                            }
                    )
                }

                val progressTransition = (expansion / 0.4f)
                    .coerceIn(0f, 1f)

                val ringAlpha =
                    (1f - progressTransition) * visiblePlayerDetail

                val seekBarAlpha =
                    progressTransition * visiblePlayerDetail

                val buttonSize = lerpDp(
                    lerpDp(44.dp, 64.dp, expansion),
                    48.dp,
                    queueProgress
                )

                val buttonX = lerpDp(
                    lerpDp(compactWidth - 56.dp, (screenWidth - 64.dp) / 2, expansion),
                    screenWidth - 72.dp,
                    queueProgress
                )

                val buttonY = lerpDp(
                    lerpDp(12.dp, fullButtonTop, expansion),
                    topInset + 36.dp,
                    queueProgress
                )

                RexyTransportButton(
                    onClick = onTogglePlayback,
                    onLongClick = onFadePlayback,
                    onLongClickLabel = if (fadePhase.nextHoldFadesIn(state.isPlaying)) "Fade in" else "Fade out",
                    onHoldStart = onFadeHoldStart,
                    onHoldEnd = onFadeHoldEnd,
                    enabled = interactive,
                    modifier = Modifier
                        .offset(x = buttonX, y = buttonY)
                        .size(buttonSize)
                        .semantics { contentDescription = if (state.isPlaying) "Pause" else "Play" }
                        .background(
                            colors.onSurface.copy(
                                alpha = expansion * (if (colors.isLight) 0.16f else 0.12f) * visiblePlayerDetail
                            ),
                            CircleShape
                        )
                ) {
                    Box(
                        contentAlignment = Alignment.Center
                    ) {
                        if (ringAlpha > 0f) {
                            key(song.uri) {
                                MiniPlayerProgressRing(playbackPosition, state.durationMs, ringAlpha)
                            }
                        }

                        RexyPlayPauseIcon(state.isPlaying)
                    }
                }

                val skipAlpha = (
                        (expansion - 0.72f) / 0.28f
                        ).coerceIn(0f, 1f) * visiblePlayerDetail

                if (expansion > 0f) {
                    RexySkipButton(
                        isNext = false,
                        enabled = expandedControlsEnabled && state.hasPrevious,
                        onClick = { skipTrack(-1) },
                        modifier = Modifier
                            .offset(
                                x = (screenWidth - 48.dp) / 2 - 83.dp,
                                y = fullButtonTop + 8.dp
                            )
                            .size(48.dp)
                            .hideFromAccessibilityUnless(expandedControlsEnabled)
                            .graphicsLayer {
                                alpha = skipAlpha
                            }
                    )

                    RexySkipButton(
                        isNext = true,
                        enabled = expandedControlsEnabled && state.hasNext,
                        onClick = { skipTrack(1) },
                        modifier = Modifier
                            .offset(
                                x = (screenWidth - 48.dp) / 2 + 83.dp,
                                y = fullButtonTop + 8.dp
                            )
                            .size(48.dp)
                            .hideFromAccessibilityUnless(expandedControlsEnabled)
                            .graphicsLayer {
                                alpha = skipAlpha
                            }
                    )
                }

                val progressX = lerpDp(
                    24.dp,
                    28.dp,
                    expansion
                )

                val progressY = lerpDp(
                    65.dp,
                    fullProgressTop,
                    expansion
                )

                val progressWidth = lerpDp(
                    compactWidth - 48.dp,
                    screenWidth - 56.dp,
                    expansion
                )

                key(song.uri, segment?.memoryId) {
                    RexySeekBar(
                        playbackPosition = playbackPosition,
                        durationMs = state.durationMs,
                        sourceOffsetMs = segment?.startMs ?: 0L,
                        expansion = expansion * visiblePlayerDetail,
                        enabled = expandedControlsEnabled,
                        onSeek = onSeek,
                        onScrubPreview = { previewPositionMs = it },
                        modifier = Modifier
                            .offset(
                                x = progressX,
                                y = progressY - lerpDp(
                                    0.dp,
                                    18.dp,
                                    expansion
                                )
                            )
                            .width(progressWidth)
                            .graphicsLayer { alpha = seekBarAlpha }
                    )
                }

                val detailsAlpha =
                    ((expansion - 0.6f) / 0.4f)
                        .coerceIn(0f, 1f) * visiblePlayerDetail

                if (expansion > 0f) {
                    Row(
                        modifier = Modifier
                            .offset(
                                x = 28.dp,
                                y = fullProgressTop + 12.dp
                            )
                            .width(screenWidth - 56.dp)
                            .hideFromAccessibilityUnless(detailsAlpha > 0f && !queueActive && !showSleepTimer)
                            .graphicsLayer {
                                alpha = detailsAlpha
                            },
                        horizontalArrangement =
                            Arrangement.SpaceBetween
                    ) {
                        ElapsedPlaybackTime(songPosition) { previewPositionMs?.let { segment?.songPosition(it) ?: it } }

                        Text(
                            text = formatPlaybackTime(
                                segment?.endMs ?: state.durationMs
                            ),
                            color = colors.onSurfaceVariant,
                            style =
                                MaterialTheme.typography.labelSmall
                        )
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = topInset + 18.dp)
                            .size(width = 40.dp, height = 5.dp)
                            .graphicsLayer {
                                alpha = detailsAlpha
                            }
                            .clip(RoundedCornerShape(50))
                            .background(
                                colors.onSurfaceVariant.copy(alpha = if (colors.isLight) 0.88f else 0.65f)
                            )
                    )

                }

                val utilityAlpha =
                    ((expansion - 0.86f) / 0.14f)
                        .coerceIn(0f, 1f) * visiblePlayerDetail

                // Prepare controls before they become visible.
                if (expanded || expansion > 0f) {
                    RexyVolumeControl(
                        enabled = expandedControlsEnabled,
                        modifier = Modifier
                            .offset(
                                x = 28.dp,
                                y = fullButtonTop + 68.dp
                            )
                            .width(screenWidth - 56.dp)
                            .hideFromAccessibilityUnless(expandedControlsEnabled)
                            .graphicsLayer {
                                alpha = utilityAlpha
                            }
                    )
                }

                if (expanded || expansion > 0f) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = bottomInset + 28.dp)
                            .width(screenWidth - 96.dp)
                            .hideFromAccessibilityUnless(expandedControlsEnabled)
                            .graphicsLayer { alpha = utilityAlpha },
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                if (canUseExpandedControls()) animateLyrics(!showLyrics)
                            },
                            enabled = expandedControlsEnabled,
                            modifier = Modifier
                                .size(44.dp)
                                .background(
                                    colors.onSurface.copy(
                                        alpha = lyricsProgress * 0.16f
                                    ),
                                    CircleShape
                                )
                                .semantics {
                                    contentDescription = if (showLyrics) {
                                        "Close lyrics"
                                    } else {
                                        "Open lyrics"
                                    }
                                }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.rexy_lyrics),
                                contentDescription = null,
                                tint = lerpColor(colors.onSurfaceVariant, colors.onSurface, lyricsProgress),
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                if (canUseExpandedControls() && sleepTimerButtonBounds != null) showSleepTimer = true
                            },
                            enabled = expandedControlsEnabled && sleepTimer.available,
                            modifier = Modifier
                                .size(44.dp)
                                .onGloballyPositioned { sleepTimerButtonBounds = it.boundsInRoot() }
                                .graphicsLayer { alpha = if (showSleepTimer) 0f else 1f }
                                .background(
                                    colors.onSurface.copy(alpha = timerHighlight.value * 0.16f),
                                    CircleShape
                                )
                                .semantics {
                                    contentDescription = if (sleepTimer.active) {
                                        "Sleep timer active"
                                    } else "Open sleep timer"
                                }
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.rexy_sleep_timer),
                                contentDescription = null,
                                tint = lerpColor(colors.onSurfaceVariant, colors.onSurface, timerHighlight.value),
                                modifier = Modifier.size(24.dp)
                            )
                        }

                        IconButton(
                            onClick = {
                                if (canUseExpandedControls() && queueButtonBounds != null) animateQueue(true)
                            },
                            enabled = expandedControlsEnabled,
                            modifier = Modifier
                                .size(44.dp)
                                .onGloballyPositioned { queueButtonBounds = it.boundsInRoot() }
                                .graphicsLayer { alpha = if (queueActive) 0f else 1f }
                                .semantics {
                                    contentDescription = "Open Up Next queue"
                                }
                        ) {
                            Box(modifier = Modifier.size(24.dp)) {
                                Icon(
                                    painter = painterResource(R.drawable.rexy_queue_lines),
                                    contentDescription = null,
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                                Icon(
                                    painter = painterResource(R.drawable.rexy_queue_triangle),
                                    contentDescription = null,
                                    tint = colors.onSurface,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }

                if (expandedControlsEnabled && !showLyrics && lyricsProgress < 0.01f) {
                    val headerButtonInset = 16.dp
                    RexyCircularPlayerButton(
                        description = "Collapse player",
                        onClick = { animateExpansion(false) },
                        modifier = Modifier.align(Alignment.TopStart).padding(top = topInset, start = headerButtonInset)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.rexy_library_chevron),
                            contentDescription = null,
                            tint = colors.onSurface.copy(alpha = 0.94f),
                            modifier = Modifier.size(20.dp).rotate(90f)
                        )
                    }
                    TextButton(
                        onClick = ::dropMemory,
                        enabled = !savingMemoryDrop,
                        colors = ButtonDefaults.textButtonColors(contentColor = colors.onSurface),
                        modifier = Modifier.align(Alignment.TopCenter)
                            .padding(top = topInset)
                            .widthIn(max = (screenWidth - 128.dp).coerceAtLeast(48.dp))
                    ) {
                        Text("Memory Drop", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (segment != null) {
                        val note = segment.note.takeIf { it.isNotBlank() }
                        Text(
                            text = "Memory Radio · ${state.currentIndex + 1} of ${state.queue.size}" +
                                (note?.let { " · $it" } ?: ""),
                            modifier = Modifier.offset(x = 28.dp, y = fullTitleTop + 50.dp)
                                .width(screenWidth - 56.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    NowPlayingMenu(
                        memoryRadioActive = segment != null,
                        onMemoryRadio = if (segment == null) onStartMemoryRadio else onExitMemoryRadio,
                        librarySong = librarySong,
                        onAdd = { playlistSong = it },
                        onInformation = { informationSong = librarySong ?: song },
                        onOpenGroup = { page, key ->
                            onOpenGroup(page, key)
                            animateExpansion(false)
                        },
                        panelTint = panelTint,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = topInset, end = headerButtonInset),
                        onOpenMemories = {
                            memoriesRequest = SongMemoriesRequest(song)
                        },
                        onRexyConnect = { showRexyConnect = true },
                        onSaveMoment = {
                            val position = readLyricPosition(song)
                            if (position == null) {
                                android.widget.Toast.makeText(context, "Playback position is unavailable.", android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                memoriesRequest = SongMemoriesRequest(song, moment = MomentSelection(position))
                            }
                        }
                    )
                }

                // Don't compose the full-screen queue machinery during normal
                // mini/full-player expansion. Keep it composed while exiting.
                if (queueActive) {
                    val displayedQueue = remember(state.queue, library) {
                        val byUri = library.associateBy { it.uri }
                        state.queue.map { track ->
                            val local = track.song?.uri?.let(byUri::get)
                            if (local == null) track else track.copy(
                                title = local.displayTitle, artist = local.displayArtist, song = local
                            )
                        }
                    }
                    RexyQueueSheet(
                        sourceBounds = queueButtonBounds,
                        panelTint = panelTint,
                        progress = queueProgressProvider,
                        interactive = showQueue,
                        onDismiss = { animateQueue(false) },
                        state = state.copy(queue = displayedQueue),
                        onTrackMoved = onQueueTrackMoved,
                        onGrab = ::grabQueue,
                        onDragBy = ::dragQueueBy,
                        onDragFinished = { open, velocity ->
                            if (showQueue) animateQueue(open, velocity)
                        },
                        onTrackSelected = { index ->
                            if (index != state.currentIndex && onQueueTrackSelected(index)) {
                                trackMotion.expectTrack(index, if (index < state.currentIndex) -1 else 1)
                            }
                        }
                    )
                }
            }
        }
        if (expandedControlsEnabled && !showLyrics && lyricsProgress < 0.01f) {
            // The snackbar needs its own accessibility pane outside the mini-player click target.
            SnackbarHost(
                hostState = memoryFeedback,
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(top = topInset + 48.dp, start = 16.dp, end = 16.dp)
            )
        }
        val timerButtonBounds = sleepTimerButtonBounds
        if (showSleepTimer && expanded && timerButtonBounds != null) {
            RexySleepTimerSheet(
                sourceBounds = timerButtonBounds,
                panelTint = panelTint,
                sourceFill = lerpColor(colors.background, colors.onSurface, timerHighlight.value * 0.16f),
                sourceIconTint = lerpColor(colors.onSurfaceVariant, colors.onSurface, timerHighlight.value),
                timer = sleepTimer,
                playback = state,
                playbackPosition = playbackPosition,
                maxHeight =
                    (screenHeight - (fullArtworkTop + fullArtworkSize) - 10.dp)
                        .coerceAtLeast(0.dp),
                onDismiss = { showSleepTimer = false }
            )
        }
    }
    playlistSong?.let {
        com.rex.rexy.feature.library.AddToPlaylistSheet(it, library, panelTint) { playlistSong = null }
    }
    informationSong?.let {
        val current = remember(library, it) {
            library.firstOrNull { song -> song.uri == it.uri }
                ?: library.singleOrNull { song -> song.mediaPath != null && song.mediaPath == it.mediaPath && song.stableKey == it.stableKey }
        }
        SongInformationSheet(current ?: it, panelTint, editable = current != null, onTagsSaved = onTagsSaved) { informationSong = null }
    }
    if (showRexyConnect) RexyConnectSheet(panelTint) { showRexyConnect = false }
    memoriesRequest?.let { request ->
        key(request) {
            SongMemoriesSheet(
                request = request,
                panelTint = panelTint,
                onDismiss = { memoriesRequest = null },
                onRelive = onReliveMoment
            )
        }
    }

}

private fun Modifier.hideFromAccessibilityUnless(visible: Boolean): Modifier =
    if (visible) this else clearAndSetSemantics { hideFromAccessibility() }

@Composable
private fun TrackLayers(
    layers: List<TrackLayer>,
    song: LocalSong,
    modifier: Modifier = Modifier,
    layerModifier: (TrackLayer) -> Modifier = { layer -> Modifier.graphicsLayer { alpha = layer.opacity } },
    content: @Composable (LocalSong) -> Unit
) {
    Box(modifier) {
        layers.forEach { layer ->
            key(layer.song.uri) {
                val current = layer.song.uri == song.uri
                Box(
                    layerModifier(layer).hideFromAccessibilityUnless(current)
                ) {
                    content(if (current) song else layer.song)
                }
            }
        }
    }
}

internal fun formatPlaybackTime(durationMs: Long): String {
    val seconds = durationMs.coerceAtLeast(0L) / 1000L
    val minutes = seconds / 60L
    val remainder = (seconds % 60L)
        .toString()
        .padStart(2, '0')

    return "$minutes:$remainder"
}

@Composable
private fun MiniPlayerProgressRing(position: State<Long>, durationMs: Long, alpha: Float) {
    val colors = MaterialTheme.colorScheme
    val ringProgress = animateFloatAsState(
        targetValue = playbackProgress(position.value, durationMs),
        animationSpec = tween(
            durationMillis = 300,
            easing = LinearEasing
        ),
        label = "Mini-player circular progress"
    )

    Canvas(
        modifier = Modifier
            .size(38.dp)
            .graphicsLayer {
                this.alpha = alpha
            }
    ) {
        val strokeWidth = 2.dp.toPx()
        val inset = strokeWidth / 2f
        val diameter = size.minDimension - strokeWidth

        drawCircle(
            color = colors.onSurface.copy(alpha = 0.16f),
            radius = diameter / 2f,
            style = Stroke(width = strokeWidth)
        )

        if (ringProgress.value > 0f) {
            drawArc(
                color = colors.onSurface,
                startAngle = -90f,
                sweepAngle = 360f * ringProgress.value,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = Size(diameter, diameter),
                style = Stroke(
                    width = strokeWidth,
                    cap = StrokeCap.Round
                )
            )
        }
    }
}

@Composable
private fun ElapsedPlaybackTime(position: State<Long>, preview: () -> Long?) {
    Text(
        text = formatPlaybackTime(preview() ?: position.value),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall
    )
}
