package com.rex.rexy.ui.player

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.rex.rexy.connect.ConnectControl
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
            compose.onNodeWithText("Connect").assertExists()
            compose.runOnIdle { ConnectControl.phase(ConnectControl.Phase.Reconnecting) }
            compose.onNodeWithText("Reconnecting").assertExists()
            compose.onNodeWithText("Disconnect").assertExists()
            compose.runOnIdle { ConnectControl.phase(ConnectControl.Phase.Connected) }
            compose.onNodeWithText("Connected over USB").assertExists()
            compose.runOnIdle { ConnectControl.phase(ConnectControl.Phase.Error, "USB access expired.") }
            compose.onNodeWithText("USB access expired.").assertExists()
            compose.onNodeWithContentDescription("Close sheet").performClick()
            compose.onNodeWithText("Rexy Connect").assertDoesNotExist()
        } finally {
            ConnectControl.phase(ConnectControl.Phase.Disconnected)
        }
    }
}
