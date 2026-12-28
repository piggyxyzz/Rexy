package com.rex.rexy.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.rex.rexy.ui.player.artworkPanelSurface
import com.rex.rexy.ui.theme.isLight

@Composable
internal fun RexyConfirmationDialog(
    title: String,
    message: String,
    action: String,
    destructive: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    panelTint: State<Color> = rememberUpdatedState(MaterialTheme.colorScheme.surfaceContainerHigh)
) {
    RexyDialog(title, action, panelTint, onDismiss, onConfirm, destructive) {
        Text(
            message, style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center
        )
    }
}

@Composable
internal fun RexyDialog(
    title: String,
    action: String,
    panelTint: State<Color>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    destructive: Boolean = false,
    content: @Composable ColumnScope.(enabled: Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val progress = remember { Animatable(0f) }
    var confirmed by remember { mutableStateOf<Boolean?>(null) }
    val latestDismiss by rememberUpdatedState(onDismiss)
    val latestConfirm by rememberUpdatedState(onConfirm)
    fun close(confirm: Boolean) {
        if (confirmed == null) confirmed = confirm
    }

    LaunchedEffect(confirmed) {
        val result = confirmed
        if (result == null) {
            progress.animateTo(1f, tween(190))
        } else {
            progress.animateTo(0f, tween(150))
            if (result) latestConfirm() else latestDismiss()
        }
    }

    Dialog(
        onDismissRequest = { close(false) },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        // The panel and scrim animate together, independently of platform dialog animations.
        SideEffect {
            window?.setWindowAnimations(0)
            window?.setDimAmount(0f)
        }
        val enabled = confirmed == null
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.matchParentSize()
                    .drawBehind { drawRect(colors.scrim, alpha = 0.48f * progress.value) }
                    .focusProperties { canFocus = false }
                    .clickable(interactionSource = null, indication = null, enabled = enabled) { close(false) }
                    .clearAndSetSemantics { hideFromAccessibility() }
            )
            Surface(
                modifier = Modifier.padding(24.dp).widthIn(max = 380.dp).fillMaxWidth()
                    .graphicsLayer {
                        alpha = progress.value
                        scaleX = 0.97f + 0.03f * progress.value
                        scaleY = scaleX
                    },
                shape = RoundedCornerShape(24.dp),
                color = colors.surface,
                contentColor = colors.onSurface,
                shadowElevation = if (colors.isLight) 3.dp else 12.dp,
                border = BorderStroke(1.dp, colors.outline)
            ) {
                Column(
                    Modifier.artworkPanelSurface(panelTint, colors.surface)
                        .verticalScroll(rememberScrollState()).padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        title, Modifier.semantics { heading() }, fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center
                    )
                    content(enabled)
                    Spacer(Modifier.height(6.dp))
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val gap = 10.dp
                        val halfWidth = (maxWidth - gap) / 2
                        FlowRow(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            RexyDialogAction("Cancel", { close(false) }, Modifier.weight(1f), enabled)
                            RexyDialogAction(
                                text = action,
                                onClick = { close(true) },
                                modifier = Modifier.widthIn(min = halfWidth),
                                enabled = enabled,
                                prominent = true,
                                destructive = destructive
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RexyDialogAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    prominent: Boolean = false,
    destructive: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.textButtonColors(
            containerColor = when {
                destructive -> colors.error
                prominent -> colors.onSurface
                else -> colors.onSurface.copy(alpha = 0.07f)
            },
            contentColor = when {
                destructive -> colors.onError
                prominent -> colors.surface
                else -> colors.onSurface
            },
            disabledContentColor = colors.onSurface.copy(alpha = 0.3f)
        ),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
    }
}
