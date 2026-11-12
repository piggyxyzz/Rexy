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
import androidx.compose.animation.core.animateDpAsState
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
            .padding(horizontal = 20.dp, vertical = 12.dp)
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
            .padding(6.dp)
    ) {
        val tabWidth = maxWidth / RexyTab.entries.size

        val indicatorOffset by animateDpAsState(
            targetValue = tabWidth * selectedTab.ordinal,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioNoBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "Rexy navigation indicator"
        )

        // One indicator moves between all four tabs.
        Box(
            modifier = Modifier
                .offset(x = indicatorOffset)
                .width(tabWidth)
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(
                    colors.onSurface.copy(
                        alpha = if (isDark) 0.09f else 0.07f
                    )
                )
        )

        // The labels remain in their original positions.
        Row(
            modifier = Modifier.fillMaxWidth()
        ) {
            RexyTab.entries.forEach { tab ->
                val isSelected = selectedTab == tab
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
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .clickable {
                            onTabSelected(tab)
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