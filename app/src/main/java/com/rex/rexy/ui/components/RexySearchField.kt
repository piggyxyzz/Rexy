package com.rex.rexy.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.ui.theme.RexyIndication
import com.rex.rexy.ui.theme.focusEdge
import com.rex.rexy.ui.theme.isLight
import com.rex.rexy.ui.theme.recessedSurface

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberRexySearchInteractions(
    query: String,
    onQueryChange: (String) -> Unit,
    active: Boolean = true
): RexySearchInteractions {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val search = remember(focusManager, keyboard) {
        RexySearchInteractions {
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }
    // Let the system dismiss the IME before clearing the query or leaving the page.
    BackHandler(enabled = active && query.isNotEmpty() && !WindowInsets.isImeVisible) {
        search.dismiss()
        onQueryChange("")
    }
    return search
}

internal class RexySearchInteractions(val dismiss: () -> Unit) {
    private var fieldBounds = Rect.Zero
    private var pageOrigin = Offset.Zero

    val fieldModifier = Modifier.onGloballyPositioned { fieldBounds = it.boundsInRoot() }
    val pageModifier = Modifier.onGloballyPositioned { pageOrigin = it.positionInRoot() }
        .pointerInput(this) {
            // Observe taps without taking clicks or scroll gestures from the page.
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                if (fieldBounds.contains(pageOrigin + down.position)) return@awaitEachGesture
                do {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.size > 1 ||
                        (change.position - down.position).getDistance() > viewConfiguration.touchSlop
                    ) break
                    if (!change.pressed) dismiss()
                } while (change.pressed)
            }
        }
}

@Composable
internal fun RexySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    showCancel: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val fill by animateColorAsState(
        if (focused) colors.surfaceContainerHighest else colors.recessedSurface,
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "Search field surface"
    )

    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f)
                .background(
                    Brush.verticalGradient(listOf(lerp(fill, colors.onSurface, 0.035f), fill)),
                    CircleShape
                )
                .indication(interaction, RexyIndication),
            interactionSource = interaction,
            placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(painterResource(R.drawable.baseline_search_24), contentDescription = null) },
            trailingIcon = if (query.isNotEmpty()) {
                {
                    Box(
                        Modifier.clip(CircleShape)
                            .clickable(role = Role.Button) { onQueryChange("") }
                            .clearAndSetSemantics { contentDescription = "Clear search" }
                            .padding(12.dp)
                    ) {
                        Text("✕", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
            } else null,
            shape = CircleShape,
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSearch() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                focusedBorderColor = if (colors.isLight) colors.focusEdge else colors.outline.copy(alpha = 0.75f),
                unfocusedBorderColor = colors.outline.copy(alpha = 0.45f)
            )
        )
        if (showCancel) {
            AnimatedVisibility(
                visible = focused,
                enter = expandHorizontally(
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                    expandFrom = Alignment.End
                ) + fadeIn(),
                exit = shrinkHorizontally(
                    spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
                    shrinkTowards = Alignment.End
                ) + fadeOut()
            ) {
                Box(
                    Modifier.padding(start = 4.dp).clip(CircleShape).clickable(role = Role.Button) {
                        onQueryChange("")
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                }
            }
        }
    }
}
