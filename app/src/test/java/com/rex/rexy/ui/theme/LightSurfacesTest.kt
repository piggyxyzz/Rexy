package com.rex.rexy.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class LightSurfacesTest {
    @Test
    fun raisedPanelsAndRecessedControlsStayOnOppositeSidesOfTheCanvas() {
        with(LightColorScheme) {
            assertTrue(raisedSurface.luminance() - background.luminance() > 0.08f)
            assertTrue(floatingSurface.compositeOver(background).luminance() > background.luminance())
            assertTrue(background.luminance() - recessedSurface.luminance() > 0.06f)
            assertTrue(recessedSurface.luminance() > surfaceContainerHighest.luminance())
        }
    }

    @Test
    fun focusedFieldsHaveAVisibleBoundary() {
        with(LightColorScheme) {
            for (fill in listOf(surfaceContainerHighest, surfaceContainer, recessedSurface)) {
                val edge = focusEdge.compositeOver(fill)
                assertTrue((fill.luminance() + 0.05f) / (edge.luminance() + 0.05f) >= 3f)
            }
        }
    }

    @Test
    fun normalTextIsReadableOnEachLightLevelAndOverDarkArtwork() {
        with(LightColorScheme) {
            val fills = listOf(background, surface, raisedSurface, surfaceContainer, recessedSurface,
                surfaceContainerHighest, floatingSurface.compositeOver(Color.Black))
            for (fill in fills) {
                for (ink in listOf(onSurface, onSurfaceVariant, error)) {
                    val ratio = (fill.luminance() + 0.05f) / (ink.luminance() + 0.05f)
                    assertTrue("$ratio for $ink on $fill", ratio >= 4.5f)
                }
            }
        }
    }
}
