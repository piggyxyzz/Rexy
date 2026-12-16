package com.rex.rexy.ui.player

import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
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
}
