
package com.rex.rexy.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.rex.rexy.R

val RexyFontFamily = FontFamily(
    Font(
        R.font.inter_regular,
        FontWeight.Normal
    ),
    Font(
        R.font.inter_medium,
        FontWeight.Medium
    ),
    Font(
        R.font.inter_semibold,
        FontWeight.SemiBold
    ),
    Font(
        R.font.inter_bold,
        FontWeight.Bold
    )
)

// Preserve Material's established sizes and line heights.
// Change only the font family.
private val baseTypography = Typography()

val Typography = Typography(
    displayLarge = baseTypography.displayLarge.copy(
        fontFamily = RexyFontFamily
    ),
    displayMedium = baseTypography.displayMedium.copy(
        fontFamily = RexyFontFamily
    ),
    displaySmall = baseTypography.displaySmall.copy(
        fontFamily = RexyFontFamily
    ),

    headlineLarge = baseTypography.headlineLarge.copy(
        fontFamily = RexyFontFamily
    ),
    headlineMedium = baseTypography.headlineMedium.copy(
        fontFamily = RexyFontFamily
    ),
    headlineSmall = baseTypography.headlineSmall.copy(
        fontFamily = RexyFontFamily
    ),

    titleLarge = baseTypography.titleLarge.copy(
        fontFamily = RexyFontFamily
    ),
    titleMedium = baseTypography.titleMedium.copy(
        fontFamily = RexyFontFamily
    ),
    titleSmall = baseTypography.titleSmall.copy(
        fontFamily = RexyFontFamily
    ),

    bodyLarge = baseTypography.bodyLarge.copy(
        fontFamily = RexyFontFamily
    ),
    bodyMedium = baseTypography.bodyMedium.copy(
        fontFamily = RexyFontFamily
    ),
    bodySmall = baseTypography.bodySmall.copy(
        fontFamily = RexyFontFamily
    ),

    labelLarge = baseTypography.labelLarge.copy(
        fontFamily = RexyFontFamily
    ),
    labelMedium = baseTypography.labelMedium.copy(
        fontFamily = RexyFontFamily
    ),
    labelSmall = baseTypography.labelSmall.copy(
        fontFamily = RexyFontFamily
    )
)
