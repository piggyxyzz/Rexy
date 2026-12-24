package com.rex.rexy.ui.player

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.test.espresso.Espresso.pressBack
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import com.rex.rexy.connect.ConnectControl
import com.rex.rexy.ui.theme.RexyTheme
import java.net.Socket
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class RexyConnectSheetTest {
    @get:Rule val compose = createComposeRule()

    @Test fun transportEventsUpdateSheetAndCanonicalCloseDismissesIt() {
        ConnectControl.phase(ConnectControl.Phase.Disconnected)
        try {
            compose.setContent {
                MaterialTheme {
                    val visible = remember { mutableStateOf(true) }
                    if (visible.value) RexyConnectSheet(
                        rememberUpdatedState(MaterialTheme.colorScheme.surface)
                    ) { visible.value = false }
                }
            }
            compose.onNodeWithText("Disconnected").assertExists()
            compose.onNodeWithText("Trusted computer").assertIsDisplayed()
            compose.onNodeWithText("Troubleshoot USB").performClick()
            compose.onNodeWithText("USB troubleshooting").assertIsDisplayed()
            pressBack()
            compose.onNodeWithText("Disconnected").assertIsDisplayed()
            compose.runOnIdle { ConnectControl.phase(ConnectControl.Phase.WaitingForHost) }
            compose.onNodeWithText("Waiting for Linux").assertExists()
            compose.onNodeWithText("Disconnect").assertExists()
            compose.runOnIdle { ConnectControl.phase(ConnectControl.Phase.Connected) }
            compose.onNodeWithText("Connected over USB").assertExists()
            compose.runOnIdle { ConnectControl.phase(ConnectControl.Phase.Error, "USB access expired.") }
            compose.onNodeWithText("USB access expired.").assertExists()
            compose.onNodeWithContentDescription("Dismiss sheet").performClick()
            compose.onNodeWithText("Rexy Connect").assertDoesNotExist()
        } finally {
            ConnectControl.phase(ConnectControl.Phase.Disconnected)
        }
    }

    @Test fun draggingTheGrabberDismissesTheScrollableConnectionSheet() {
        val visible = mutableStateOf(true)
        compose.setContent {
            RexyTheme {
                if (visible.value) {
                    RexyConnectSheet(rememberUpdatedState(MaterialTheme.colorScheme.surface)) { visible.value = false }
                }
            }
        }
        val grabber = compose.onNodeWithContentDescription("Dismiss sheet")
        val drag = with(compose.density) { 126.dp.toPx() }
        grabber.performTouchInput {
            swipe(center, center + Offset(0f, drag), durationMillis = 380)
        }
        compose.waitUntil(5_000) { !visible.value }
    }

    @Test fun pairingCodeAndApprovalUpdateInDarkAppearance() {
        ConnectControl.resume()
        ConnectControl.phase(ConnectControl.Phase.Disconnected)
        val session = checkNotNull(ConnectControl.start(Socket()))
        try {
            compose.setContent {
                RexyTheme(darkTheme = true) {
                    RexyConnectSheet(rememberUpdatedState(MaterialTheme.colorScheme.surface)) {}
                }
            }
            compose.runOnIdle {
                val pin = ConnectControl.state.value.trusted ?: "a".repeat(64)
                assertTrue(ConnectControl.showComparison(session, pin, "12345678"))
            }
            compose.onNodeWithText("Verify this computer").assertIsDisplayed()
            compose.onNodeWithText("1234 5678").assertIsDisplayed()
            compose.onNodeWithText("Codes match").performClick()
            compose.waitUntil(5_000) { ConnectControl.state.value.pending?.approvedOnPhone == true }
            compose.onNodeWithText("Waiting for Linux").assertIsNotEnabled()
            compose.onNodeWithText("Decline").performClick()
            compose.waitUntil(5_000) { ConnectControl.state.value.phase == ConnectControl.Phase.Error }
            compose.onNodeWithText("USB connection error").assertIsDisplayed()
        } finally {
            ConnectControl.end(session)
            ConnectControl.phase(ConnectControl.Phase.Disconnected)
        }
    }
}
