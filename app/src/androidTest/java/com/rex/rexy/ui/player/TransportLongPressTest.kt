package com.rex.rexy.ui.player

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class TransportLongPressTest {
    @get:Rule val compose = createComposeRule()

    @Test fun longPressDoesNotAlsoTriggerTheRegularTap() {
        var taps = 0
        var holds = 0
        compose.setContent {
            RexyTheme {
                RexyTransportButton(onClick = { taps++ }, onLongClick = { holds++ }) {
                    Text("Transport")
                }
            }
        }
        compose.onNodeWithText("Transport").performClick()
        compose.runOnIdle {
            assertEquals(1, taps)
            assertEquals(0, holds)
        }
        compose.onNodeWithText("Transport").performTouchInput { longClick() }
        compose.runOnIdle {
            assertEquals(1, taps)
            assertEquals(1, holds)
        }
    }

    @Test fun continuousHoldStopsAtReleaseWithoutAnExtraTap() {
        var taps = 0
        var discrete = 0
        var started = 0L
        val released = mutableListOf<Long>()
        compose.setContent {
            RexyTheme {
                RexyTransportButton(
                    onClick = { taps++ },
                    onLongClick = { discrete++ },
                    onHoldStart = { ++started },
                    onHoldEnd = { released += it }
                ) { Text("Transport") }
            }
        }

        val control = compose.onNodeWithText("Transport")
        control.performClick()
        compose.runOnIdle { assertEquals(1, taps) }

        control.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(800L)
        compose.runOnIdle {
            assertEquals(1L, started)
            assertEquals(emptyList<Long>(), released)
        }
        control.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(1L), released)
            assertEquals(1, taps)
            assertEquals(0, discrete)
        }

        control.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(800L)
        control.performTouchInput { cancel() }
        compose.runOnIdle {
            assertEquals(listOf(1L, 2L), released)
            assertEquals(1, taps)
            assertEquals(0, discrete)
        }

        // TalkBack's discrete long-click action has no pointer release to wait for.
        control.performSemanticsAction(SemanticsActions.OnLongClick)
        compose.runOnIdle {
            assertEquals(1, discrete)
            assertEquals(2L, started)
            assertEquals(listOf(1L, 2L), released)
        }
    }
}
