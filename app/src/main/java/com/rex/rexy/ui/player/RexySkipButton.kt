package com.rex.rexy.ui.player

import com.rex.rexy.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.foundation.indication
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rex.rexy.ui.theme.RexyIndication

@Composable
internal fun RexySkipButton(
    isNext: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme

    RexyTransportButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .semantics {
                contentDescription =
                    if (isNext) "Next track" else "Previous track"
            }
    ) {
        Icon(
            painter = painterResource(if (isNext) R.drawable.rexy_skip_next else R.drawable.rexy_skip_previous),
            contentDescription = null,
            tint = colors.onSurface.copy(alpha = if (enabled) 0.90f else 0.25f),
            modifier = Modifier.size(24.dp)
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RexyTransportButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }

    if (onLongClick != null) {
        Box(
            modifier = modifier
                .minimumInteractiveComponentSize()
                .size(40.dp)
                .clip(CircleShape)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = RexyIndication,
                    enabled = enabled,
                    role = Role.Button,
                    onLongClickLabel = onLongClickLabel,
                    onLongClick = onLongClick,
                    onClick = onClick
                ),
            contentAlignment = Alignment.Center
        ) { content() }
        return
    }

    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        IconButton(
            onClick = onClick,
            modifier = modifier.indication(interactionSource, RexyIndication),
            enabled = enabled,
            interactionSource = interactionSource,
            content = content
        )
    }
}
