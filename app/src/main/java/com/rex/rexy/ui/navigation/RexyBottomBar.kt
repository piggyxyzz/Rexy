package com.rex.rexy.ui.navigation

import com.rex.rexy.ui.theme.floatingSurface
import com.rex.rexy.ui.theme.floatingEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.ui.DragVelocityTracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private const val LABEL_REVEAL_DISTANCE = 0.5f

private val indicatorSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 360f,
    visibilityThreshold = 0.005f
)

private val pillGrabSpec = tween<Float>(durationMillis = 65, easing = FastOutSlowInEasing)
private val pillReleaseSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 460f
)

@Composable
fun RexyBottomBar(
    selectedTab: RexyTab,
    onTabSelected: (RexyTab) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.background.luminance() < 0.5f

    val shellShape = RoundedCornerShape(30.dp)

    // A slightly brighter upper surface creates depth.
    val topSurfaceColor = if (isDark) {
        lerp(colors.surface, colors.onSurface, 0.025f)
    } else {
        colors.surfaceBright
    }

    val surfaceFill = Brush.verticalGradient(
        colors = listOf(topSurfaceColor, colors.floatingSurface)
    )

    val edgeHighlight = Brush.verticalGradient(
        colors = listOf(
            colors.onSurface.copy(
                alpha = if (isDark) 0.10f else 0.07f
            ),
            colors.onSurface.copy(alpha = 0.03f),
            colors.onSurface.copy(
                alpha = if (isDark) 0.09f else colors.floatingEdge.alpha
            )
        )
    )

    BoxWithConstraints(
        modifier = modifier
            .navigationBarsPadding()
            .padding(start = 20.dp, end = 20.dp, bottom = RexyBottomChrome.navigationOuterPadding)
            .fillMaxWidth()
            .shadow(
                elevation = RexyBottomChrome.navigationShadow(colors),
                shape = shellShape,
                clip = false
            )
            .clip(shellShape)
            .background(brush = surfaceFill)
            .border(
                width = 1.dp,
                brush = edgeHighlight,
                shape = shellShape
            )
            .padding(RexyBottomChrome.navigationInnerPadding)
    ) {
        val tabs = RexyTab.entries
        val tabWidth = maxWidth / tabs.size

        val density = LocalDensity.current
        val tabWidthPx = with(density) { tabWidth.toPx() }
        val textMeasurer = rememberTextMeasurer()
        val labelStyle = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
        val labelWidths = remember(textMeasurer, labelStyle, density) {
            tabs.map { tab ->
                with(density) { textMeasurer.measure(tab.title, labelStyle, maxLines = 1).size.width.toDp() }
            }
        }
        val pillWidths = labelWidths.mapIndexed { index, labelWidth ->
            val available = if (index == 0 || index == tabs.lastIndex) {
                tabWidth * 1.5f - 12.dp
            } else {
                tabWidth * 2f - 24.dp
            }
            (labelWidth + 46.dp).coerceIn(tabWidth, available.coerceAtLeast(tabWidth))
        }
        val pillWidthsPx = with(density) { pillWidths.map { it.toPx() } }

        val scope = rememberCoroutineScope()

        val latestSelectedTab by rememberUpdatedState(selectedTab)
        val latestOnTabSelected by rememberUpdatedState(onTabSelected)

        var indicatorPosition by remember {
            mutableFloatStateOf(selectedTab.ordinal.toFloat())
        }

        val pillPosition = remember { { indicatorPosition } }
        var indicatorVelocity by remember { mutableFloatStateOf(0f) }
        var indicatorTarget by remember { mutableStateOf(selectedTab) }
        var departingTab by remember { mutableStateOf<RexyTab?>(null) }
        var isDragging by remember { mutableStateOf(false) }
        val pillLift = remember { Animatable(0f) }
        var liftJob by remember { mutableStateOf<Job?>(null) }
        var pillTouched by remember { mutableStateOf(false) }
        var pillTapConfirmed by remember { mutableStateOf(false) }

        fun startPillLift() {
            pillTouched = true
            pillTapConfirmed = false
            liftJob?.cancel()
            liftJob = scope.launch {
                pillLift.animateTo(1f, pillGrabSpec)
                if (pillTapConfirmed && !pillTouched) {
                    pillLift.animateTo(0f, pillReleaseSpring)
                }
            }
        }

        fun releasePillLift() {
            pillTouched = false
            // Let a quick, successful tap finish its visual lift without holding up the click.
            if (pillTapConfirmed && liftJob?.isActive == true) return
            liftJob?.cancel()
            liftJob = scope.launch { pillLift.animateTo(0f, pillReleaseSpring) }
        }

        var settleJob by remember { mutableStateOf<Job?>(null) }
        val dragPreview by remember {
            derivedStateOf {
                if (isDragging) tabs[indicatorPosition.roundToInt()] else null
            }
        }
        val departureUnderPill by remember {
            derivedStateOf {
                departingTab?.takeIf {
                    !isDragging && abs(indicatorPosition - it.ordinal) < LABEL_REVEAL_DISTANCE
                }
            }
        }
        val layoutDirection = LocalLayoutDirection.current
        val maxPosition = tabs.lastIndex.toFloat()

        fun settleTo(tab: RexyTab) {
            val destination = tab.ordinal.toFloat()
            val nearbyTab = tabs[indicatorPosition.roundToInt()]
            // Keep the visible label eligible while the pill leaves its lane.
            // Tabs the pill is only passing through should stay icon-only.
            departingTab = nearbyTab.takeIf {
                it != tab && (isDragging || it == indicatorTarget || it == departingTab)
            }
            settleJob?.cancel()
            isDragging = false
            indicatorTarget = tab

            settleJob = scope.launch {
                val distance = abs(destination - indicatorPosition)
                if (distance > 0f) {
                    // Limit momentum near the anchor so a fast retarget cannot overshoot it.
                    val speedLimit = distance * 17f
                    animate(
                        initialValue = indicatorPosition,
                        targetValue = destination,
                        initialVelocity = indicatorVelocity.coerceIn(-speedLimit, speedLimit),
                        animationSpec = indicatorSpring
                    ) { value, velocity ->
                        indicatorPosition = value.coerceIn(0f, maxPosition)
                        indicatorVelocity = if (indicatorPosition == value) velocity else 0f
                    }
                }
                indicatorPosition = destination
                indicatorVelocity = 0f
            }
        }

        fun commit(tab: RexyTab) {
            if (isDragging || indicatorTarget != tab) {
                settleTo(tab)
            }
            latestOnTabSelected(tab)
        }

        LaunchedEffect(selectedTab) {
            if (indicatorTarget != selectedTab && !isDragging) settleTo(selectedTab)
        }

        // Draw the traveling capsule behind the four stable touch targets.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(RexyBottomChrome.navigationTabHeight)
                .drawWithCache {
                    val inset = RexyBottomChrome.navigationInnerPadding.toPx()
                    val restHeight = size.height - 4.dp.toPx()
                    val pillFill = if (isDark) lerp(colors.surface, colors.onSurface, 0.16f) else colors.surfaceContainerHighest
                    val liftedFill = lerp(pillFill, if (isDark) colors.onSurface else colors.surfaceBright, if (isDark) 0.055f else 0.12f)
                    onDrawBehind {
                        val position = indicatorPosition
                        val width = pillWidthAt(position, pillWidthsPx)
                        val lift = pillLift.value.coerceIn(0f, 1f)
                        val center = pillCenter(position, size.width / tabs.size, width, size.width)
                        val expandedWidth = width + minOf(width * 0.04f, inset) * lift
                        val expandedHeight = restHeight * (1f + 0.07f * lift)
                        val physicalCenter = if (layoutDirection == LayoutDirection.Ltr) center else size.width - center
                        drawRoundRect(
                            color = lerp(pillFill, liftedFill, lift),
                            topLeft = Offset(physicalCenter - expandedWidth / 2f, (size.height - expandedHeight) / 2f),
                            size = Size(expandedWidth, expandedHeight),
                            cornerRadius = CornerRadius(expandedHeight / 2f)
                        )
                    }
                }
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .pointerInput(tabWidthPx, layoutDirection, pillWidthsPx) {
                    if (tabWidthPx <= 0f) return@pointerInput
                    val direction = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f

                    fun dragBy(delta: Float) {
                        indicatorPosition = (indicatorPosition + direction * delta / tabWidthPx)
                            .coerceIn(0f, maxPosition)
                    }

                    awaitEachGesture {
                        val down = awaitFirstDown(pass = PointerEventPass.Initial)
                        // The child can consume this down in Main. The drag detector starts at the next event.
                        awaitPointerEvent(PointerEventPass.Main)
                        val touchX = if (direction > 0f) down.position.x else size.width - down.position.x
                        val position = indicatorPosition
                        val width = pillWidthAt(position, pillWidthsPx)
                        val center = pillCenter(position, tabWidthPx, width, tabWidthPx * tabs.size)
                        if (touchX !in (center - width / 2f)..(center + width / 2f)) {
                            return@awaitEachGesture
                        }

                        startPillLift()
                        val velocityTracker = DragVelocityTracker()
                        var completed = false
                        try {
                            val dragStart = awaitHorizontalTouchSlopOrCancellation(down.id) { change, overSlop ->
                                settleJob?.cancel()
                                indicatorVelocity = 0f
                                isDragging = true
                                velocityTracker.addDelta(
                                    change.uptimeMillis, down.uptimeMillis, change.position.x - down.position.x
                                )
                                dragBy(overSlop)
                                change.consume()
                            } ?: return@awaitEachGesture

                            completed = horizontalDrag(dragStart.id) { change ->
                                val delta = change.positionChange().x
                                velocityTracker.addDelta(change.uptimeMillis, change.previousUptimeMillis, delta)
                                dragBy(delta)
                                change.consume()
                            }
                        } finally {
                            releasePillLift()
                            if (isDragging) {
                                if (completed) {
                                    val releaseTime = currentEvent.changes.first().uptimeMillis
                                    indicatorVelocity = direction * velocityTracker.velocity(releaseTime) / tabWidthPx
                                    val projected = indicatorPosition +
                                        (indicatorVelocity * 0.12f).coerceIn(-0.65f, 0.65f)
                                    commit(tabs[projected.coerceIn(0f, maxPosition).roundToInt()])
                                } else {
                                    settleTo(latestSelectedTab)
                                }
                            }
                        }
                    }
                }
        ) {
            val highlightedTab = dragPreview ?: selectedTab
            RexyTab.entries.forEach { tab ->
                RexyBottomTab(
                    tab = tab,
                    selected = selectedTab == tab,
                    highlighted = highlightedTab == tab || departureUnderPill == tab,
                    pillPosition = pillPosition,
                    pillWidth = pillWidths[tab.ordinal],
                    labelWidth = labelWidths[tab.ordinal],
                    tabWidth = tabWidth,
                    labelStyle = labelStyle,
                    onClick = {
                        if (pillTouched && !isDragging) pillTapConfirmed = true
                        commit(tab)
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

private fun pillWidthAt(position: Float, widths: List<Float>): Float {
    val start = position.toInt()
    val end = (start + 1).coerceAtMost(widths.lastIndex)
    return widths[start] + (widths[end] - widths[start]) * (position - start)
}

private fun pillCenter(position: Float, tabWidth: Float, pillWidth: Float, barWidth: Float): Float {
    val halfWidth = pillWidth.coerceAtMost(barWidth) / 2f
    return ((position + 0.5f) * tabWidth).coerceIn(halfWidth, barWidth - halfWidth)
}

@Composable
private fun RexyBottomTab(
    tab: RexyTab,
    selected: Boolean,
    highlighted: Boolean,
    pillPosition: () -> Float,
    pillWidth: Dp,
    labelWidth: Dp,
    tabWidth: Dp,
    labelStyle: TextStyle,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val layoutDirection = LocalLayoutDirection.current
    val foreground = animateColorAsState(
        targetValue = if (highlighted) colors.onSurface else colors.onSurfaceVariant,
        animationSpec = tween(200),
        label = "Rexy ${tab.title} foreground"
    )
    val labelVisibility = animateFloatAsState(
        targetValue = if (highlighted) 1f else 0f,
        animationSpec = tween(150),
        label = "Rexy ${tab.title} label"
    )
    val iconRes = when (tab) {
        RexyTab.Home -> R.drawable.baseline_home_24
        RexyTab.Discover -> R.drawable.baseline_explore_24
        RexyTab.Search -> R.drawable.baseline_search_24
        RexyTab.Library -> R.drawable.baseline_library_music_24
    }
    val visibleLabelWidth = labelWidth.coerceAtMost((pillWidth - 46.dp).coerceAtLeast(0.dp))
    val labelSpace = visibleLabelWidth + 6.dp

    fun labelReveal(): Float {
        val proximity = (1f - abs(pillPosition() - tab.ordinal) / LABEL_REVEAL_DISTANCE)
            .coerceIn(0f, 1f)
        return proximity * labelVisibility.value
    }

    Box(
        modifier = modifier
            .height(RexyBottomChrome.navigationTabHeight)
            .selectable(
                selected = selected,
                role = Role.Tab,
                interactionSource = null,
                onClick = onClick
            )
            .semantics { contentDescription = tab.title },
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .wrapContentSize(unbounded = true)
                .width(20.dp + labelSpace)
                .clearAndSetSemantics { }
                .graphicsLayer {
                    val lane = tabWidth.toPx()
                    val shift = pillCenter(tab.ordinal.toFloat(), lane, pillWidth.toPx(), lane * RexyTab.entries.size) -
                        (tab.ordinal + 0.5f) * lane
                    val direction = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
                    translationX = direction * shift * labelReveal()
                },
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = null,
                tint = foreground.value,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer {
                        val direction = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
                        translationX = direction * labelSpace.toPx() / 2f * (1f - labelReveal())
                    }
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = tab.title,
                style = labelStyle,
                color = foreground.value,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .widthIn(max = visibleLabelWidth)
                    .graphicsLayer {
                        val reveal = labelReveal()
                        val direction = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
                        alpha = reveal
                        translationX = -direction * 4.dp.toPx() * (1f - reveal)
                    }
            )
        }
    }
}
