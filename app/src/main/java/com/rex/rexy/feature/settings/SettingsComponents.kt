package com.rex.rexy.feature.settings

import com.rex.rexy.ui.theme.isLight
import androidx.annotation.DrawableRes
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.ui.components.RexyBackButton
import com.rex.rexy.ui.navigation.RexyFloatingPage

private val rowPadding = 16.dp
private val iconSize = 20.dp
private val rowGap = 12.dp

@Composable
internal fun SettingsBackButton(onClick: () -> Unit, enabled: Boolean = true) {
    RexyBackButton(onClick = onClick, enabled = enabled)
}

/** Scrollable Settings content with a Library-style floating, stationary back action. */
@Composable
internal fun SettingsScrollingPage(
    scroll: ScrollState,
    onBack: () -> Unit,
    contentPadding: PaddingValues,
    verticalArrangement: Arrangement.Vertical,
    modifier: Modifier = Modifier,
    backEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    val topInset = WindowInsets.safeDrawing.asPaddingValues()
    RexyFloatingPage(
        scrollOffset = { scroll.value },
        modifier = modifier,
        header = { SettingsBackButton(onClick = onBack, enabled = backEnabled) }
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .verticalScroll(scroll)
                .padding(top = topInset.calculateTopPadding())
                .padding(contentPadding),
            verticalArrangement = verticalArrangement,
            content = content
        )
    }
}

@Composable
internal fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 4.dp).semantics { heading() }
        )
        SettingsPanel {
            Column { content() }
        }
    }
}

@Composable
internal fun SettingsPanel(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        content = content
    )
}

@Composable
internal fun SettingsDivider(afterIcon: Boolean = true) {
    HorizontalDivider(
        modifier = Modifier.padding(
            start = if (afterIcon) rowPadding + iconSize + rowGap else rowPadding,
            end = rowPadding
        ),
        color = with(MaterialTheme.colorScheme) { outlineVariant.copy(alpha = if (isLight) 0.75f else 0.38f) }
    )
}

@Composable
internal fun SettingsNavigationRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    SettingsRow(icon, title, subtitle, enabled, Modifier.clickable(enabled, role = Role.Button, onClick = onClick)) {
        Icon(
            painterResource(R.drawable.rexy_library_chevron),
            contentDescription = null,
            modifier = Modifier.size(18.dp).scale(scaleX = direction, scaleY = 1f),
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.38f)
        )
    }
}

@Composable
internal fun SettingsToggleRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    SettingsRow(
        icon, title, subtitle, enabled = true,
        modifier = Modifier.toggleable(
            value = checked,
            interactionSource = interactions,
            indication = LocalIndication.current,
            role = Role.Switch,
            onValueChange = onCheckedChange
        )
    ) {
        RexySwitch(checked, interactions)
    }
}

@Composable
private fun SettingsRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String?,
    enabled: Boolean,
    modifier: Modifier,
    trailing: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val alpha = if (enabled) 1f else 0.38f
    Row(
        modifier.fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = rowPadding, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(rowGap)
    ) {
        Icon(painterResource(icon), null, Modifier.size(iconSize), colors.onSurfaceVariant.copy(alpha = alpha))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                color = colors.onSurface.copy(alpha = alpha))
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant.copy(alpha = alpha))
            }
        }
        trailing()
    }
}
