package com.rex.rexy.ui.player

import com.rex.rexy.ui.theme.isLight
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.rex.rexy.ui.theme.RexyFontFamily

internal class RexyPopupState {
    var expanded by mutableStateOf(false)
        private set
    internal val progress = mutableFloatStateOf(0f)
    internal var velocity by mutableFloatStateOf(0f)
    internal var visible by mutableStateOf(false)
    internal var anchorReady by mutableStateOf(false)

    // Crossfade the morph with the actual sort label and chevron at the anchor.
    internal fun sortReveal() = (progress.floatValue / 0.32f).coerceIn(0f, 1f)

    fun open() { expanded = true }
    fun dismiss() { expanded = false }
}

@Composable
internal fun rememberRexyPopupState(): RexyPopupState = remember { RexyPopupState() }

@Composable
internal fun RexyOverflowMenu(
    description: String,
    panelTint: State<Color>,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    enabled: Boolean = true,
    content: @Composable RexyPopupActions.() -> Unit
) {
    val state = rememberRexyPopupState()
    val colors = MaterialTheme.colorScheme
    RexyCircularPlayerButton(
        description = description,
        onClick = state::open,
        enabled = enabled,
        modifier = modifier,
        faceVisible = { !state.visible || !state.anchorReady },
        overlay = { RexyAnimatedPopup(state, panelTint, compact = compact, content = content) }
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(3) { Box(Modifier.size(3.dp).background(colors.onSurface.copy(alpha = 0.94f), CircleShape)) }
        }
    }
}

@Composable
internal fun RexyCircularPlayerButton(
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    faceVisible: () -> Boolean = { true },
    overlay: @Composable () -> Unit = {},
    enabled: Boolean = true,
    icon: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val glow by animateFloatAsState(
        targetValue = if (pressed) 0.20f else 0.09f,
        animationSpec = tween(if (pressed) 100 else 220),
        label = "Circular player button press"
    )
    Box(
        modifier.size(48.dp).semantics { contentDescription = description }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.matchParentSize()
                    .graphicsLayer { alpha = if (faceVisible()) 1f else 0f }
                    .background(colors.onSurface.copy(alpha = glow), CircleShape)
                    .border(1.dp, colors.onSurface.copy(alpha = 0.07f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                icon()
            }
            overlay()
        }
    }
}

@Composable
internal fun RexyAnimatedPopup(
    state: RexyPopupState,
    panelTint: State<Color>,
    compact: Boolean = false,
    sortAnchor: Boolean = false,
    content: @Composable RexyPopupActions.() -> Unit
) {
    LaunchedEffect(state, state.expanded, state.anchorReady) {
        if (state.expanded) {
            state.visible = true
            if (!state.anchorReady) return@LaunchedEffect
        }
        val endpoint = if (state.expanded) 1f else 0f
        if (state.progress.floatValue != endpoint) {
            animate(state.progress.floatValue, endpoint, state.velocity, animationSpec = popupSpring) { value, velocity ->
                state.progress.floatValue = value.coerceIn(0f, 1f)
                state.velocity = if (state.progress.floatValue == value) velocity else 0f
            }
        }
        state.progress.floatValue = endpoint
        state.velocity = 0f
        state.visible = state.expanded
        if (!state.expanded) state.anchorReady = false
    }
    if (state.visible) {
        RexyPopupSurface(
            panelTint, state.progress, state.expanded, compact, sortAnchor,
            surfaceAlpha = { if (sortAnchor) state.sortReveal() else 1f },
            onAnchorReady = { state.anchorReady = true },
            onDismiss = state::dismiss, onReopen = state::open
        ) {
            RexyPopupActions(state, compact).content()
        }
    }
}

internal class RexyPopupActions(private val state: RexyPopupState, private val compact: Boolean = false) {
    @Composable
    fun RexyPopupItem(
        label: String,
        divider: Boolean = false,
        enabled: Boolean = true,
        dismissOnClick: Boolean = true,
        @DrawableRes leadingIcon: Int? = null,
        onClick: () -> Unit
    ) {
        RexyPopupItem(divider = divider, enabled = enabled, dismissOnClick = dismissOnClick, text = {
            Text(label, fontFamily = RexyFontFamily, fontWeight = FontWeight.Medium, fontSize = if (compact) 14.sp else 15.sp)
        }, leadingIcon = leadingIcon, onClick = onClick)
    }

    @Composable
    fun RexyPopupItem(
        divider: Boolean = false,
        enabled: Boolean = true,
        text: @Composable () -> Unit,
        dismissOnClick: Boolean = true,
        @DrawableRes leadingIcon: Int? = null,
        modifier: Modifier = Modifier,
        onClick: () -> Unit
    ) {
        val dividerColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
        val padding = MenuDefaults.DropdownMenuItemContentPadding
        val dividerModifier = if (divider) Modifier.drawBehind {
            val left = padding.calculateLeftPadding(layoutDirection).toPx()
            val right = size.width - padding.calculateRightPadding(layoutDirection).toPx()
            if (right > left) {
                val y = size.height - 0.5f
                drawLine(dividerColor, Offset(left, y), Offset(right, y), strokeWidth = 1f)
            }
        } else Modifier
        DropdownMenuItem(
            text = text, modifier = modifier.then(dividerModifier), enabled = enabled,
            leadingIcon = leadingIcon?.let { icon ->
                {
                    Icon(
                        painter = painterResource(icon),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                }
            },
            onClick = {
                if (state.expanded) {
                    if (dismissOnClick) state.dismiss()
                    onClick()
                }
            }
        )
    }
}

private val popupSpring = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = 420f,
    visibilityThreshold = 0.003f
)

private const val POPUP_REVEAL_START = 0.5f

private fun popupBounds(source: Rect, destination: Size, amount: Float): Rect {
    val remaining = 1f - amount
    return Rect(
        left = source.left * remaining,
        top = source.top * remaining,
        right = source.right + (destination.width - source.right) * amount,
        bottom = source.bottom + (destination.height - source.bottom) * amount
    )
}

private fun popupRadius(source: Rect, bounds: Rect, finalRadius: Float, amount: Float): Float {
    val sourceRadius = source.minDimension / 2f
    return (sourceRadius + (finalRadius - sourceRadius) * amount)
        .coerceAtMost(bounds.minDimension / 2f)
}

@Composable
private fun RexyPopupSurface(
    panelTint: State<Color>,
    progress: State<Float>,
    expanded: Boolean,
    compact: Boolean,
    sortAnchor: Boolean,
    surfaceAlpha: () -> Float,
    onAnchorReady: () -> Unit,
    onDismiss: () -> Unit,
    onReopen: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val popupCorner = if (compact) 15.dp else 20.dp
    val anchorSpace = 40.dp
    val anchorSpacePx = with(density) { anchorSpace.roundToPx() }
    val edgeMarginPx = with(density) { 8.dp.roundToPx() }
    var sourceBounds by remember { mutableStateOf<Rect?>(null) }
    var openPanelSize by remember { mutableStateOf(IntSize.Zero) }
    val currentOnAnchorReady by rememberUpdatedState(onAnchorReady)
    val currentExpanded by rememberUpdatedState(expanded)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentOnReopen by rememberUpdatedState(onReopen)

    val positionProvider = remember(edgeMarginPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize
            ): IntOffset {
                val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
                val maxY = (windowSize.height - popupContentSize.height).coerceAtLeast(0)
                val marginX = edgeMarginPx.coerceAtMost(maxX / 2)
                val marginY = edgeMarginPx.coerceAtMost(maxY / 2)
                val preferredX = if (layoutDirection == LayoutDirection.Ltr) {
                    anchorBounds.right - popupContentSize.width
                } else {
                    anchorBounds.left
                }
                val x = preferredX.coerceIn(marginX, maxX - marginX)
                val y = anchorBounds.top.coerceIn(marginY, maxY - marginY)
                sourceBounds = Rect(
                    left = (anchorBounds.left - x).toFloat(),
                    top = (anchorBounds.top - y).toFloat(),
                    right = (anchorBounds.right - x).toFloat(),
                    bottom = (anchorBounds.bottom - y).toFloat()
                )
                currentOnAnchorReady()
                return IntOffset(x, y)
            }
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, excludeFromSystemGesture = false)
    ) {
        // Reserve space above the final menu so its source can draw inside the popup.
        Box(
            modifier = Modifier.then(if (sortAnchor) Modifier.graphicsLayer { alpha = surfaceAlpha() } else Modifier).pointerInput(anchorSpacePx, popupCorner) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    val source = sourceBounds ?: return@awaitEachGesture
                    val panelOrigin = Offset(0f, anchorSpacePx.toFloat())
                    val panelSize = Size(size.width.toFloat(), (size.height - anchorSpacePx).coerceAtLeast(0).toFloat())
                    val position = down.position - panelOrigin
                    val amount = progress.value
                    val bounds = popupBounds(source.translate(-panelOrigin), panelSize, amount)
                    val corner = popupRadius(source, bounds, popupCorner.toPx(), amount)
                    val outline = RoundRect(bounds, CornerRadius(corner))
                    if (currentExpanded && amount >= 0.9f && outline.contains(position)) {
                        return@awaitEachGesture
                    }

                    // The unused part of the popup also blocks touches from reaching the underlying content.
                    down.consume()
                    awaitPointerEvent(PointerEventPass.Main)
                    val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                    up.consume()
                    if (!currentExpanded && source.contains(down.position)) {
                        currentOnReopen()
                    } else if (!outline.contains(position) || source.contains(down.position)) {
                        currentOnDismiss()
                    }
                }
            }
        ) {
            // Menu actions can change the option list immediately while it is closing.
            val closingSize = if (!expanded && openPanelSize != IntSize.Zero) {
                with(density) { Modifier.size(openPanelSize.width.toDp(), openPanelSize.height.toDp()) }
            } else {
                Modifier
            }
            Box(
                modifier = Modifier
                    .padding(top = anchorSpace)
                    .then(closingSize)
                    .onSizeChanged { if (expanded) openPanelSize = it }
                    .drawWithCache {
                        val gradient = artworkPanelGradient(panelTint.value, colors.surface, size.height)
                        val clip = Path()
                        val finalRadius = popupCorner.toPx()
                        val dotRadius = 1.5.dp.toPx()
                        val dotSpacing = 6.dp.toPx()
                        val borderWidth = 1.dp.toPx()
                        val borderInset = borderWidth / 2f
                        val borderStyle = Stroke(borderWidth)
                        val panelEdge = if (colors.isLight) colors.onSurface.copy(alpha = 0.14f) else colors.outline.copy(alpha = 0.55f)
                        val sourceFill = lerp(colors.background, colors.onSurface, 0.09f)
                        onDrawWithContent {
                            val source = sourceBounds
                                ?.translate(Offset(0f, -anchorSpacePx.toFloat()))
                                ?: return@onDrawWithContent
                            val amount = progress.value
                            val bounds = popupBounds(source, size, amount)
                            val radius = popupRadius(source, bounds, finalRadius, amount)

                            drawArtworkPanelFill(bounds, radius, amount, sourceFill, colors.surface, gradient)
                            if (amount > POPUP_REVEAL_START) {
                                clip.rewind()
                                clip.addRoundRect(RoundRect(bounds, CornerRadius(radius)))
                                clipPath(clip) { this@onDrawWithContent.drawContent() }
                            }
                            if (bounds.minDimension > borderWidth) {
                                drawRoundRect(
                                    color = lerp(colors.onSurface.copy(alpha = 0.07f), panelEdge, amount),
                                    topLeft = bounds.topLeft + Offset(borderInset, borderInset),
                                    size = Size(bounds.width - borderWidth, bounds.height - borderWidth),
                                    cornerRadius = CornerRadius((radius - borderInset).coerceAtLeast(0f)),
                                    style = borderStyle
                                )
                            }

                            val dotAlpha = (1f - amount / 0.42f).coerceIn(0f, 1f)
                            if (!sortAnchor && dotAlpha > 0f) {
                                for (dot in -1..1) {
                                    drawCircle(
                                        color = colors.onSurface.copy(alpha = 0.94f * dotAlpha),
                                        radius = dotRadius,
                                        center = bounds.center + Offset(dot * dotSpacing, 0f)
                                    )
                                }
                            }
                        }
                    }
            ) {
                Column(
                    modifier = Modifier
                        .width(IntrinsicSize.Max)
                        .graphicsLayer {
                            val reveal = ((progress.value - POPUP_REVEAL_START) /
                                (0.94f - POPUP_REVEAL_START)).coerceIn(0f, 1f)
                            alpha = FastOutSlowInEasing.transform(reveal)
                            translationY = -6.dp.toPx() * (1f - reveal)
                        }
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = if (compact) 2.dp else 8.dp)
                        .then(if (!expanded) Modifier.semantics { hideFromAccessibility() } else Modifier),
                    content = content
                )
            }
        }
    }
}

