package com.rex.rexy.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

internal val DarkColorScheme = darkColorScheme(
    primary = RexyColors.DarkText,
    onPrimary = RexyColors.DarkBackground,
    primaryContainer = RexyColors.DarkContainerHigh,
    onPrimaryContainer = RexyColors.DarkText,
    primaryFixed = RexyColors.DarkFixed,
    primaryFixedDim = RexyColors.DarkFixedDim,
    onPrimaryFixed = RexyColors.DarkOnFixed,
    onPrimaryFixedVariant = RexyColors.DarkOnFixedVariant,
    secondary = RexyColors.DarkMuted,
    onSecondary = RexyColors.DarkBackground,
    secondaryContainer = RexyColors.DarkContainerHigh,
    onSecondaryContainer = RexyColors.DarkText,
    secondaryFixed = RexyColors.DarkFixed,
    secondaryFixedDim = RexyColors.DarkFixedDim,
    onSecondaryFixed = RexyColors.DarkOnFixed,
    onSecondaryFixedVariant = RexyColors.DarkOnFixedVariant,
    tertiary = RexyColors.DarkMuted,
    onTertiary = RexyColors.DarkBackground,
    tertiaryContainer = RexyColors.DarkContainerHigh,
    onTertiaryContainer = RexyColors.DarkText,
    tertiaryFixed = RexyColors.DarkFixed,
    tertiaryFixedDim = RexyColors.DarkFixedDim,
    onTertiaryFixed = RexyColors.DarkOnFixed,
    onTertiaryFixedVariant = RexyColors.DarkOnFixedVariant,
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
    inverseSurface = RexyColors.DarkInverseSurface,
    inverseOnSurface = RexyColors.DarkOnFixed,
    inversePrimary = RexyColors.DarkOnFixed,
    onError = RexyColors.DarkBackground,
    onErrorContainer = RexyColors.DarkError,
    scrim = Color.Black
)

internal val LightColorScheme = lightColorScheme(
    primary = RexyColors.LightText,
    onPrimary = RexyColors.LightSurface,
    primaryContainer = RexyColors.LightRecessed,
    onPrimaryContainer = RexyColors.LightText,
    primaryFixed = RexyColors.LightRecessed,
    primaryFixedDim = RexyColors.LightSelected,
    onPrimaryFixed = RexyColors.LightText,
    onPrimaryFixedVariant = RexyColors.LightMuted,
    secondary = RexyColors.LightMuted,
    onSecondary = RexyColors.LightSurface,
    secondaryContainer = RexyColors.LightRecessed,
    onSecondaryContainer = RexyColors.LightText,
    secondaryFixed = RexyColors.LightRecessed,
    secondaryFixedDim = RexyColors.LightSelected,
    onSecondaryFixed = RexyColors.LightText,
    onSecondaryFixedVariant = RexyColors.LightMuted,
    tertiary = RexyColors.LightMuted,
    onTertiary = RexyColors.LightSurface,
    tertiaryContainer = RexyColors.LightRecessed,
    onTertiaryContainer = RexyColors.LightText,
    tertiaryFixed = RexyColors.LightRecessed,
    tertiaryFixedDim = RexyColors.LightSelected,
    onTertiaryFixed = RexyColors.LightText,
    onTertiaryFixedVariant = RexyColors.LightMuted,
    background = RexyColors.LightBackground,
    onBackground = RexyColors.LightText,
    surface = RexyColors.LightSurface,
    onSurface = RexyColors.LightText,
    surfaceVariant = RexyColors.LightRecessed,
    onSurfaceVariant = RexyColors.LightMuted,
    surfaceDim = RexyColors.LightRecessed,
    surfaceBright = RexyColors.LightSurface,
    surfaceContainerLowest = RexyColors.LightBackground,
    surfaceContainerLow = RexyColors.LightSurface,
    surfaceContainer = RexyColors.LightInset,
    surfaceContainerHigh = RexyColors.LightSurface,
    surfaceContainerHighest = RexyColors.LightSelected,
    surfaceTint = RexyColors.LightText,
    outline = RexyColors.LightDivider,
    outlineVariant = RexyColors.LightDivider,
    error = RexyColors.LightError,
    errorContainer = RexyColors.LightErrorContainer,
    inverseSurface = RexyColors.DarkSurface,
    inverseOnSurface = RexyColors.DarkText,
    inversePrimary = RexyColors.DarkText,
    onError = RexyColors.LightSurface,
    onErrorContainer = RexyColors.LightError,
    scrim = Color.Black
)

internal val ColorScheme.isLight: Boolean get() = background == RexyColors.LightBackground

// Light panels lift off the canvas. In dark mode each existing container keeps its tonal elevation.
internal val ColorScheme.raisedSurface: Color get() = if (isLight) surface else surfaceContainer
internal val ColorScheme.recessedSurface: Color get() = if (isLight) surfaceVariant else surfaceContainerHigh
internal val ColorScheme.floatingSurface: Color get() = if (isLight) surface.copy(alpha = 0.97f) else surface

// Metadata moves into the most saturated part of the artwork gradient when lyrics open.
internal val ColorScheme.onAtmosphereVariant: Color
    get() = if (isLight) lerp(onSurfaceVariant, onSurface, 0.42f) else onSurfaceVariant
internal val ColorScheme.focusEdge: Color get() = onSurfaceVariant.copy(alpha = 0.82f)
internal val ColorScheme.floatingEdge: Color get() = if (isLight) onSurface.copy(alpha = 0.09f) else outline

/** Shared outlined field colors for metadata, lyric, memory and playlist editors inside sheets. */
@Composable
internal fun rexyEditorColors() = with(MaterialTheme.colorScheme) {
    if (isLight) OutlinedTextFieldDefaults.colors(
        unfocusedContainerColor = recessedSurface,
        focusedContainerColor = surfaceContainer,
        focusedBorderColor = focusEdge,
        unfocusedBorderColor = outlineVariant
    ) else OutlinedTextFieldDefaults.colors()
}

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
