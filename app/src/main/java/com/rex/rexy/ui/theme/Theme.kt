package com.rex.rexy.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkColorScheme = darkColorScheme(
    primary = RexyColors.DarkText,
    onPrimary = RexyColors.DarkBackground,

    secondary = RexyColors.DarkMuted,
    onSecondary = RexyColors.DarkBackground,

    background = RexyColors.DarkBackground,
    onBackground = RexyColors.DarkText,

    surface = RexyColors.DarkSurface,
    onSurface = RexyColors.DarkText,

    surfaceVariant = RexyColors.DarkSurface,
    onSurfaceVariant = RexyColors.DarkMuted,

    outline = RexyColors.DarkDivider
)

private val LightColorScheme = lightColorScheme(
    primary = RexyColors.LightText,
    onPrimary = RexyColors.LightBackground,

    secondary = RexyColors.LightMuted,
    onSecondary = RexyColors.LightBackground,

    background = RexyColors.LightBackground,
    onBackground = RexyColors.LightText,

    surface = RexyColors.LightSurface,
    onSurface = RexyColors.LightText,

    surfaceVariant = RexyColors.LightSurface,
    onSurfaceVariant = RexyColors.LightMuted,

    outline = RexyColors.LightDivider
)

@Composable
fun RexyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) {
            DarkColorScheme
        } else {
            LightColorScheme
        },
        typography = Typography,
        content = content
    )
}