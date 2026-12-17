package com.rex.rexy.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RexySongRowPressTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun rowTonesOnDownAndRecoversWhenScrollingClaimsTheGesture() {
        var clicks = 0
        var scrolled = { false }
        compose.setContent {
            RexyTheme(darkTheme = false) {
                val state = rememberLazyListState()
                scrolled = { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
                LazyColumn(Modifier.height(240.dp), state = state) {
                    items(20) { index ->
                        Text(
                            "Song $index",
                            Modifier.fillMaxWidth()
                                .height(48.dp)
                                .background(Color.White)
                                .rexySongRowClick { clicks++ }
                                .testTag("row-$index")
                        )
                    }
                }
            }
        }
        val row = compose.onNodeWithTag("row-2")
        fun red(): Float {
            val pixels = row.captureToImage().toPixelMap()
            return pixels[pixels.width * 3 / 4, pixels.height / 2].red
        }
        val idle = red()
        compose.mainClock.autoAdvance = false
        row.performTouchInput { down(center) }
        compose.mainClock.advanceTimeByFrame()
        assertTrue(red() < idle - 0.02f)
        row.performTouchInput { cancel() }
        compose.mainClock.advanceTimeBy(400)
        assertEquals(idle, red(), 0.01f)

        row.performTouchInput { down(center) }
        val travel = with(compose.density) { 24.dp.toPx() }
        row.performTouchInput {
            moveBy(Offset(0f, -travel))
            cancel()
        }
        compose.mainClock.autoAdvance = true
        compose.runOnIdle {
            assertTrue(scrolled())
            assertEquals(0, clicks)
        }
        assertEquals(idle, red(), 0.01f)
        row.performClick()
        compose.runOnIdle { assertEquals(1, clicks) }
    }
}
