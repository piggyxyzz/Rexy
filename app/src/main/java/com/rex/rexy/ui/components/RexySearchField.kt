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
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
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

internal val LocalSearchFocus = staticCompositionLocalOf<RexySearchFocus?> { null }

/** Install at the root of each window that hosts search so sibling controls share the gesture gate. */
@Composable
internal fun RexySearchFocusHost(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val focus = remember { RexySearchFocus() }
    CompositionLocalProvider(LocalSearchFocus provides focus) {
        Box(modifier.then(focus.outsideTaps), content = content)
    }
}

@Composable
private fun rememberDismissSearchFocus(): () -> Unit {
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    return remember(focusManager, keyboard) {
        {
            focusManager.clearFocus()
            keyboard?.hide()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun rememberRexySearchInteractions(
    query: String,
    onQueryChange: (String) -> Unit,
    active: Boolean = true
): RexySearchInteractions {
    val host = LocalSearchFocus.current
    val focus = host ?: remember { RexySearchFocus() }
    val dismiss = rememberDismissSearchFocus()
    // Let the system dismiss the IME before clearing the query or leaving the page.
    BackHandler(enabled = active && query.isNotEmpty() && !WindowInsets.isImeVisible) {
        dismiss()
        onQueryChange("")
    }
    return RexySearchInteractions(dismiss, focus, if (host == null) focus.outsideTaps else Modifier)
}

internal class RexySearchInteractions(
    val dismiss: () -> Unit,
    val focus: RexySearchFocus,
    val pageModifier: Modifier
)

internal class RexySearchFocus {
    class Field(val dismiss: () -> Unit) {
        var coordinates: LayoutCoordinates? = null
    }

    private var hostCoordinates: LayoutCoordinates? = null
    private var focused: Field? = null

    fun dismissFocusedField() {
        focused?.dismiss?.invoke()
    }

    fun update(field: Field, isFocused: Boolean) {
        if (isFocused) focused = field
        else if (focused === field) focused = null
    }

    val outsideTaps = Modifier.onGloballyPositioned { hostCoordinates = it }
        .pointerInput(this) {
            awaitEachGesture {
                val down = awaitFirstDown(pass = PointerEventPass.Initial)
                val field = focused ?: return@awaitEachGesture
                val host = hostCoordinates?.takeIf { it.isAttached } ?: return@awaitEachGesture
                val fieldCoordinates = field.coordinates?.takeIf { it.isAttached }
                if (fieldCoordinates != null && host.localBoundingBoxOf(fieldCoordinates).contains(down.position)) {
                    return@awaitEachGesture
                }

                // Reserve the tap before children can show press feedback. Scroll handlers
                // can still claim the unconsumed movement when the pointer crosses slop.
                down.consume()
                var singlePointer = true
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val primary = event.changes.firstOrNull { it.id == down.id }
                    if (primary != null &&
                        (primary.position - down.position).getDistance() > viewConfiguration.touchSlop
                    ) return@awaitEachGesture
                    if (event.changes.any { it.id != down.id }) singlePointer = false
                    val released = primary?.changedToUp() == true
                    for (change in event.changes) {
                        if (change.pressed != change.previousPressed) change.consume()
                    }
                    if (released && singlePointer && focused === field) field.dismiss()
                } while (event.changes.any { it.pressed })
            }
        }
}

@Composable
internal fun RexySearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    onSearch: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    showCancel: Boolean = false,
    searchInteractions: RexySearchInteractions? = null
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focus = searchInteractions?.focus ?: LocalSearchFocus.current
    val dismiss = rememberDismissSearchFocus()
    val field = remember(dismiss) { RexySearchFocus.Field(dismiss) }
    DisposableEffect(focus, field) {
        onDispose { focus?.update(field, isFocused = false) }
    }
    val fill by animateColorAsState(
        if (focused) colors.surfaceContainerHighest else colors.recessedSurface,
        spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "Search field surface"
    )

    Row(
        modifier.fillMaxWidth().onGloballyPositioned { field.coordinates = it },
        verticalAlignment = Alignment.CenterVertically
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = Modifier.weight(1f)
                .onFocusChanged { focus?.update(field, it.isFocused) }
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
            keyboardActions = KeyboardActions(onSearch = { (onSearch ?: dismiss)() }),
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
                        dismiss()
                    }.heightIn(min = 48.dp).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Cancel", style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
                }
            }
        }
    }
}
