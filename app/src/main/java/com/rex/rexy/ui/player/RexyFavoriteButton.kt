package com.rex.rexy.ui.player

import com.rex.rexy.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun RexyFavoriteButton(
    isFavorite: Boolean,
    onToggle: () -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val heartScale by animateFloatAsState(
        targetValue = if (isFavorite) 1.08f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "Favorite heart scale"
    )
    val heartColor by animateColorAsState(
        targetValue = if (isFavorite) colors.onSurface else colors.onSurfaceVariant,
        animationSpec = tween(200),
        label = "Favorite heart color"
    )

    IconButton(
        onClick = onToggle,
        enabled = enabled,
        modifier = modifier.semantics {
            contentDescription = if (isFavorite) {
                "Remove from Favorites"
            } else {
                "Add to Favorites"
            }
        }
    ) {
        Icon(
            painter = painterResource(if (isFavorite) R.drawable.rexy_favorite_filled else R.drawable.rexy_favorite_outline),
            contentDescription = null,
            tint = heartColor,
            modifier = Modifier.size(24.dp).graphicsLayer {
                scaleX = heartScale
                scaleY = heartScale
            }
        )
    }
}
