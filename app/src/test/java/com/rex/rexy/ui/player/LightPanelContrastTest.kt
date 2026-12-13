package com.rex.rexy.ui.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.rex.rexy.ui.theme.RexyColors
import org.junit.Assert.assertTrue
import org.junit.Test

class LightPanelContrastTest {
    @Test
    fun mutedTextStaysReadableOnArtworkTints() {
        val muted = RexyColors.LightMuted
        val accents = listOf(null, Color.Black, Color.White, Color.Red, Color.Green, Color.Blue,
            Color.Cyan, Color.Magenta, Color.Yellow)
        for (accent in accents) {
            val panel = artworkPanelTint(RexyColors.LightSurface, muted, accent)
            val contrast = (panel.luminance() + 0.05f) / (muted.luminance() + 0.05f)
            assertTrue("Contrast $contrast for $accent", contrast >= 4.5f)
        }
    }
}
