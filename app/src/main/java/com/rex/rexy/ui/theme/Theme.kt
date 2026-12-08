package com.rex.rexy.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color

internal val DarkColorScheme = darkColorScheme(
    primary = RexyColors.DarkText,
    onPrimary = RexyColors.DarkBackground,
    primaryContainer = RexyColors.DarkContainerHigh,
    onPrimaryContainer = RexyColors.DarkText,
    primaryFixed = RexyColors.LightContainerHigh,
    primaryFixedDim = RexyColors.LightContainerHighest,
    onPrimaryFixed = RexyColors.LightText,
    onPrimaryFixedVariant = RexyColors.LightMuted,
    secondary = RexyColors.DarkMuted,
    onSecondary = RexyColors.DarkBackground,
    secondaryContainer = RexyColors.DarkContainerHigh,
    onSecondaryContainer = RexyColors.DarkText,
    secondaryFixed = RexyColors.LightContainerHigh,
    secondaryFixedDim = RexyColors.LightContainerHighest,
    onSecondaryFixed = RexyColors.LightText,
    onSecondaryFixedVariant = RexyColors.LightMuted,
    tertiary = RexyColors.DarkMuted,
    onTertiary = RexyColors.DarkBackground,
    tertiaryContainer = RexyColors.DarkContainerHigh,
    onTertiaryContainer = RexyColors.DarkText,
    tertiaryFixed = RexyColors.LightContainerHigh,
    tertiaryFixedDim = RexyColors.LightContainerHighest,
    onTertiaryFixed = RexyColors.LightText,
    onTertiaryFixedVariant = RexyColors.LightMuted,
    background = RexyColors.DarkBackground,
    onBackground = RexyColors.DarkText,
    surface = RexyColors.DarkSurface,
    onSurface = RexyColors.DarkText,
    surfaceVariant = RexyColors.DarkSurface,
    onSurfaceVariant = RexyColors.DarkMuted,
    surfaceDim = RexyColors.DarkContainer,
    surfaceBright = RexyColors.DarkContainerHigh,
    surfaceContainerLowest = RexyColors.DarkBackground,
    surfaceContainerLow = RexyColors.DarkSurface,
    surfaceContainer = RexyColors.DarkContainer,
    surfaceContainerHigh = RexyColors.DarkContainerHigh,
    surfaceContainerHighest = RexyColors.DarkContainerHighest,
    surfaceTint = RexyColors.DarkText,
    outline = RexyColors.DarkDivider,
    outlineVariant = RexyColors.DarkDivider,
    error = RexyColors.DarkError,
    errorContainer = RexyColors.DarkErrorContainer,
    inverseSurface = RexyColors.LightSurface,
    inverseOnSurface = RexyColors.LightText,
    inversePrimary = RexyColors.LightText,
    onError = RexyColors.DarkBackground,
    onErrorContainer = RexyColors.DarkError,
    scrim = Color.Black
)

internal val LightColorScheme = lightColorScheme(
    primary = RexyColors.LightText,
    onPrimary = RexyColors.LightBackground,
    primaryContainer = RexyColors.LightContainerHigh,
    onPrimaryContainer = RexyColors.LightText,
    primaryFixed = RexyColors.LightContainerHigh,
    primaryFixedDim = RexyColors.LightContainerHighest,
    onPrimaryFixed = RexyColors.LightText,
    onPrimaryFixedVariant = RexyColors.LightMuted,
    secondary = RexyColors.LightMuted,
    onSecondary = RexyColors.LightBackground,
    secondaryContainer = RexyColors.LightContainerHigh,
    onSecondaryContainer = RexyColors.LightText,
    secondaryFixed = RexyColors.LightContainerHigh,
    secondaryFixedDim = RexyColors.LightContainerHighest,
    onSecondaryFixed = RexyColors.LightText,
    onSecondaryFixedVariant = RexyColors.LightMuted,
    tertiary = RexyColors.LightMuted,
    onTertiary = RexyColors.LightBackground,
    tertiaryContainer = RexyColors.LightContainerHigh,
    onTertiaryContainer = RexyColors.LightText,
    tertiaryFixed = RexyColors.LightContainerHigh,
    tertiaryFixedDim = RexyColors.LightContainerHighest,
    onTertiaryFixed = RexyColors.LightText,
    onTertiaryFixedVariant = RexyColors.LightMuted,
    background = RexyColors.LightBackground,
    onBackground = RexyColors.LightText,
    surface = RexyColors.LightSurface,
    onSurface = RexyColors.LightText,
    surfaceVariant = RexyColors.LightContainerHigh,
    onSurfaceVariant = RexyColors.LightMuted,
    surfaceDim = RexyColors.LightContainerHigh,
    surfaceBright = RexyColors.LightBackground,
    surfaceContainerLowest = RexyColors.LightBackground,
    surfaceContainerLow = RexyColors.LightSurface,
    surfaceContainer = RexyColors.LightContainer,
    surfaceContainerHigh = RexyColors.LightContainerHigh,
    surfaceContainerHighest = RexyColors.LightContainerHighest,
    surfaceTint = RexyColors.LightText,
    outline = RexyColors.LightDivider,
    outlineVariant = RexyColors.LightDivider,
    error = RexyColors.LightError,
    errorContainer = RexyColors.LightErrorContainer,
    inverseSurface = RexyColors.DarkSurface,
    inverseOnSurface = RexyColors.DarkText,
    inversePrimary = RexyColors.DarkText,
    onError = RexyColors.LightBackground,
    onErrorContainer = RexyColors.LightError,
    scrim = Color.Black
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
        typography = Typography
    ) {
        // Must sit INSIDE MaterialTheme: MaterialTheme installs its own
        // ripple, and a provider placed outside it would be overridden.
        CompositionLocalProvider(
            LocalIndication provides RexyIndication
        ) {
            content()
        }
    }
}
