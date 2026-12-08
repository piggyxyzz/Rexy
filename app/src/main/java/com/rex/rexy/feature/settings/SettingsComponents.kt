package com.rex.rexy.feature.settings

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.rex.rexy.R

private val rowPadding = 16.dp
private val iconSize = 22.dp
private val rowGap = 12.dp

@Composable
internal fun SettingsBackButton(onClick: () -> Unit, enabled: Boolean = true) {
    val tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1f else -1f
    Box(
        modifier = Modifier.size(48.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Back" },
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(22.dp)) {
            val tip = center - Offset(7.dp.toPx() * direction, 0f)
            val end = center + Offset(7.dp.toPx() * direction, 0f)
            val diagonal = 6.dp.toPx()
            val stroke = 1.8.dp.toPx()
            drawLine(tint, tip, end, stroke, StrokeCap.Round)
            drawLine(tint, tip, tip + Offset(diagonal * direction, -diagonal), stroke, StrokeCap.Round)
            drawLine(tint, tip, tip + Offset(diagonal * direction, diagonal), stroke, StrokeCap.Round)
        }
    }
}

@Composable
internal fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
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
        shape = RoundedCornerShape(24.dp),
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
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    )
}

@Composable
internal fun SettingsNavigationRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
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
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val interactions = remember { MutableInteractionSource() }
    SettingsRow(
        icon, title, subtitle, enabled = true,
        modifier = Modifier.toggleable(
            value = checked,
            interactionSource = interactions,
            indication = null,
            role = Role.Switch,
            onValueChange = onCheckedChange
        ).clearAndSetSemantics {
            contentDescription = "$title, $subtitle"
        }
    ) {
        RexySwitch(checked, interactions)
    }
}

@Composable
private fun SettingsRow(
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    enabled: Boolean,
    modifier: Modifier,
    trailing: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val alpha = if (enabled) 1f else 0.38f
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = rowPadding, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(rowGap)
    ) {
        Icon(painterResource(icon), null, Modifier.size(iconSize), colors.onSurfaceVariant.copy(alpha = alpha))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                color = colors.onSurface.copy(alpha = alpha))
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant.copy(alpha = alpha))
        }
        trailing()
    }
}
