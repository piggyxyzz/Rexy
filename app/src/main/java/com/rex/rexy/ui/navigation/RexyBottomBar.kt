package com.rex.rexy.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import com.rex.rexy.R
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.animation.core.animate
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.delay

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
    val topGlassColor = if (isDark) {
        lerp(colors.surface, colors.onSurface, 0.025f)
    } else {
        lerp(colors.surface, Color.White, 0.20f)
    }

    val glassFill = Brush.verticalGradient(
        colors = listOf(
            topGlassColor.copy(alpha = 0.94f),
            colors.surface.copy(
                alpha = if (isDark) 0.85f else 0.90f
            )
        )
    )

// Fine edge lighting, strongest near the upper edge.
    val edgeHighlight = Brush.verticalGradient(
        colors = listOf(
            colors.onSurface.copy(
                alpha = if (isDark) 0.10f else 0.08f
            ),
            colors.onSurface.copy(alpha = 0.03f),
            colors.onSurface.copy(
                alpha = if (isDark) 0.09f else 0.06f
            )
        )
    )

    BoxWithConstraints(
        modifier = modifier
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = RexyBottomChrome.navigationOuterPadding)
            .fillMaxWidth()
            .shadow(
                elevation = 8.dp,
                shape = shellShape,
                clip = false
            )
            .clip(shellShape)
            .background(brush = glassFill)
            .border(
                width = 1.dp,
                brush = edgeHighlight,
                shape = shellShape
            )
            .padding(RexyBottomChrome.navigationInnerPadding)
    ) {
        val tabs = RexyTab.entries
        val tabWidth = maxWidth / tabs.size

        val tabWidthPx = with(LocalDensity.current) {
            tabWidth.toPx()
        }

        val scope = rememberCoroutineScope()

        val latestSelectedTab by rememberUpdatedState(selectedTab)
        val latestOnTabSelected by rememberUpdatedState(onTabSelected)

        var indicatorPosition by remember {
            mutableFloatStateOf(selectedTab.ordinal.toFloat())
        }

        var isDragging by remember {
            mutableStateOf(false)
        }

        var settleJob by remember {
            mutableStateOf<Job?>(null)
        }

        fun settleTo(
            tab: RexyTab,
            notify: Boolean = true
        ) {
            settleJob?.cancel()
            isDragging = false

            settleJob = scope.launch {
                animate(
                    initialValue = indicatorPosition,
                    targetValue = tab.ordinal.toFloat(),
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                ) { value, _ ->
                    indicatorPosition = value.coerceIn(
                        0f,
                        tabs.lastIndex.toFloat()
                    )
                }

                indicatorPosition = tab.ordinal.toFloat()

                // Change the screen only after settling.
                if (notify && tab != latestSelectedTab) {
                    latestOnTabSelected(tab)
                }
            }
        }

        LaunchedEffect(selectedTab) {
            if (indicatorPosition != selectedTab.ordinal.toFloat()) {
                settleTo(selectedTab, notify = false)
            }
        }

        val indicatorOffset = tabWidth * indicatorPosition

        val highlightedTab = tabs[
            indicatorPosition.roundToInt()
                .coerceIn(0, tabs.lastIndex)
        ]

        // One indicator moves between all four tabs.
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .height(RexyBottomChrome.navigationTabHeight)
                .clip(RoundedCornerShape(24.dp))
                .background(
                    colors.onSurface.copy(
                        alpha = if (isDark) 0.09f else 0.07f
                    )
                )
        )

        // The labels remain in their original positions.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(tabWidthPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false
                        )

                        val pillLeft =
                            indicatorPosition * tabWidthPx

                        val pillRight =
                            pillLeft + tabWidthPx

                        // Only begin dragging from the indicator.
                        if (
                            down.position.x < pillLeft ||
                            down.position.x > pillRight
                        ) {
                            return@awaitEachGesture
                        }

                        val dragStart =
                            awaitHorizontalTouchSlopOrCancellation(
                                down.id
                            ) { change, overSlop ->

                                settleJob?.cancel()
                                isDragging = true

                                indicatorPosition = (
                                        indicatorPosition +
                                                overSlop / tabWidthPx
                                        ).coerceIn(
                                        0f,
                                        tabs.lastIndex.toFloat()
                                    )

                                change.consume()
                            }

                        if (dragStart == null) {
                            return@awaitEachGesture
                        }

                        val completed = horizontalDrag(
                            dragStart.id
                        ) { change ->

                            indicatorPosition = (
                                    indicatorPosition +
                                            change.positionChange().x /
                                            tabWidthPx
                                    ).coerceIn(
                                    0f,
                                    tabs.lastIndex.toFloat()
                                )

                            change.consume()
                        }

                        val destination = if (completed) {
                            tabs[
                                indicatorPosition.roundToInt()
                                    .coerceIn(0, tabs.lastIndex)
                            ]
                        } else {
                            latestSelectedTab
                        }

                        settleTo(destination)
                    }
                }
        ) {
            RexyTab.entries.forEach { tab ->
                val tapFeedback = remember {
                    MutableInteractionSource()
                }

                val tapIndication = LocalIndication.current

                val tapCenter = Offset(
                    x = tabWidthPx / 2f,
                    y = with(LocalDensity.current) {
                        24.dp.toPx()
                    }
                )

                val isSelected = highlightedTab == tab
                val iconRes = when (tab) {
                    RexyTab.Home -> R.drawable.baseline_home_24
                    RexyTab.Discover -> R.drawable.baseline_explore_24
                    RexyTab.Search -> R.drawable.baseline_search_24
                    RexyTab.Library -> R.drawable.baseline_library_music_24
                }

                val foregroundColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    animationSpec = tween(
                        durationMillis = 200
                    ),
                    label = "Rexy ${tab.title} foreground"
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(RexyBottomChrome.navigationTabHeight)
                        .clip(RoundedCornerShape(24.dp))
                        .indication(
                            interactionSource = tapFeedback,
                            indication = tapIndication
                        )
                        .clickable(
                            interactionSource = null,
                            indication = null
                        ) {
                            scope.launch {
                                val press = PressInteraction.Press(tapCenter)

                                tapFeedback.emit(press)
                                delay(80L)
                                tapFeedback.emit(
                                    PressInteraction.Release(press)
                                )
                            }

                            settleTo(tab)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            painter = painterResource(id = iconRes),
                            contentDescription = null,
                            tint = foregroundColor,
                            modifier = Modifier.size(20.dp)
                        )

                        Spacer(modifier = Modifier.height(2.dp))

                        Text(
                            text = tab.title,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) {
                                FontWeight.SemiBold
                            } else {
                                FontWeight.Normal
                            },
                            color = foregroundColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
