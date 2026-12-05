package com.rex.rexy.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.Switch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.data.settings.RexySettings
import androidx.compose.foundation.clickable

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenStorage: () -> Unit
) {
    Column(
        modifier = Modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(
                start = 20.dp,
                end = 20.dp,
                top = 8.dp,
                bottom = 24.dp
            )
    ) {
        TextButton(
            onClick = onBack
        ) {
            Text("← Settings")
        }

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold
        )

        Spacer(Modifier.height(8.dp))

        Text(
            text = "Placeholders first. Real controls come next.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(24.dp))

        SettingsSection(
            title = "Appearance",
            items = listOf(
                "Theme and colors",
                "Now Playing layout",
                "Animations"
            )
        )

        Spacer(Modifier.height(16.dp))

        SettingsSection(
            title = "Playback",
            items = listOf(
                "Audio behavior",
                "Mini-player",
                "Queue options"
            )
        )

        Spacer(Modifier.height(16.dp))

        SettingsSection(
            title = "Lyrics",
            items = listOf(
                "Timing defaults"
            ),
            trailingContent = {
                KeepScreenAwakeSetting()

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .padding(horizontal = 16.dp)
                        .background(
                            MaterialTheme.colorScheme.outline
                                .copy(alpha = 0.45f)
                        )
                )

                LyricsFetchingSetting()
            }
        )

        Spacer(Modifier.height(16.dp))

        SettingsSection(
            title = "Library & Data",
            items = listOf(
                "Scanning and sorting",
                "Cache & Storage",
                "Backup and restore"
            ),
            actions = mapOf(
                "Cache & Storage" to onOpenStorage
            )
        )

        Spacer(Modifier.height(16.dp))

        SettingsSection(
            title = "About Rexy",
            items = listOf(
                "Version",
                "Credits",
                "Feedback"
            )
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    items: List<String>,
    actions: Map<String, () -> Unit> = emptyMap(),
    trailingContent: (@Composable () -> Unit)? = null
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
        )
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(
                    horizontal = 16.dp,
                    vertical = 10.dp
                )
            )

            items.forEachIndexed { index, item ->
                SettingsPlaceholderRow(
                    title = item,
                    showDivider = index < items.lastIndex ||
                            trailingContent != null,
                    onClick = actions[item]
                )
            }

            trailingContent?.invoke()
        }
    }
}

@Composable
private fun SettingsPlaceholderRow(
    title: String,
    showDivider: Boolean,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (onClick != null) {
                        Modifier.clickable(onClick = onClick)
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )

                Spacer(Modifier.height(4.dp))

                Text(
                    text = if (title == "Cache & Storage") {
                        "View storage usage and manage downloads."
                    } else {
                        "Coming soon"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.width(12.dp))

            Box(
                modifier = Modifier
                    .background(
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f),
                        CircleShape
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) {
                Text(
                    text = "›",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (showDivider) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .padding(horizontal = 16.dp)
                    .background(
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
                    )
            )
        }
    }
}

@Composable
private fun LyricsFetchingSetting() {
    val context = LocalContext.current

    var enabled by remember {
        mutableStateOf(
            RexySettings.autoFetchLyrics(context)
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = 16.dp,
                vertical = 14.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = "Automatically fetch lyrics",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = "Fetch missing lyrics when opening the Lyrics view.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.width(12.dp))

        Switch(
            checked = enabled,
            onCheckedChange = {
                enabled = it
                RexySettings.setAutoFetchLyrics(
                    context,
                    it
                )
            }
        )
    }
}

@Composable
private fun KeepScreenAwakeSetting() {
    val context = LocalContext.current

    var enabled by remember {
        mutableStateOf(
            RexySettings.keepLyricsScreenAwake(context)
        )
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = 16.dp,
                vertical = 14.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f)
        ) {
            Text(
                text = "Keep screen awake",
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )

            Spacer(Modifier.height(4.dp))

            Text(
                text = "Prevent the screen from turning off while viewing lyrics.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.width(12.dp))

        Switch(
            checked = enabled,
            onCheckedChange = {
                enabled = it

                RexySettings.setKeepLyricsScreenAwake(
                    context,
                    it
                )
            }
        )
    }
}