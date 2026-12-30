package com.rex.rexy.feature.search

import android.net.Uri
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.ui.components.RexySearchFocusHost
import com.rex.rexy.ui.theme.RexyIndication
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SearchFocusTest {
    @get:Rule val compose = createComposeRule()

    @Test fun outsideGesturesInLight() = checkOutsideGestures(dark = false)
    @Test fun outsideGesturesInDark() = checkOutsideGestures(dark = true)

    private fun checkOutsideGestures(dark: Boolean) {
        val query = mutableStateOf("")
        val songs = List(80) { index ->
            LocalSong(index.toLong(), "Fixture %02d".format(index), "Artist", 1000,
                Uri.parse("content://test/search/$index"))
        }
        val played = mutableStateOf<LocalSong?>(null)
        val interaction = MutableInteractionSource()
        var presses = 0
        var navigation = 0
        var longClicks = 0
        var haptics = 0
        compose.setContent {
            RexyTheme(darkTheme = dark) {
                CompositionLocalProvider(LocalHapticFeedback provides object : HapticFeedback {
                    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                        haptics++
                    }
                }) {
                    LaunchedEffect(interaction) {
                        interaction.interactions.collect { if (it is PressInteraction.Press) presses++ }
                    }
                    RexySearchFocusHost(Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize().imePadding()) {
                            Box(Modifier.weight(1f)) {
                                SearchScreen(songs, true, false, false, {}, query.value, { query.value = it },
                                    { song, _ -> played.value = song })
                            }
                            Text(
                                "Open another tab",
                                Modifier.combinedClickable(
                                    interactionSource = interaction,
                                    indication = RexyIndication,
                                    onLongClick = { longClicks++ },
                                    onClick = { navigation++ }
                                ).padding(16.dp)
                            )
                        }
                    }
                }
            }
        }

        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("Fixture")
        field.performSemanticsAction(SemanticsActions.SetSelection) { it(0, 3, false) }
        assertEquals(TextRange(0, 3), field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("Fixture 00").fetchSemanticsNodes().isNotEmpty()
        }
        val firstSong = compose.onNodeWithText("Fixture 00")
        firstSong.performTouchInput { click() }
        field.assertIsNotFocused().assertTextContains("Fixture")
        compose.runOnIdle { assertEquals(null, played.value) }
        firstSong.performTouchInput { click() }
        compose.waitUntil(5_000) { played.value == songs.first() }

        field.performTouchInput { click() }
        compose.onNode(hasScrollToIndexAction()).performTouchInput { swipeUp() }
        field.assertIsFocused().assertTextContains("Fixture")
        firstSong.assertIsNotDisplayed()

        val chrome = compose.onNodeWithText("Open another tab")
        val hapticsBefore = compose.runOnIdle { haptics }
        chrome.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(800)
        compose.runOnIdle {
            assertEquals(0, presses)
            assertEquals(0, longClicks)
            assertEquals(hapticsBefore, haptics)
        }
        chrome.performTouchInput { up() }
        field.assertIsNotFocused().assertTextContains("Fixture")
        compose.runOnIdle { assertEquals(0, navigation) }
        chrome.performTouchInput { click() }
        compose.runOnIdle {
            assertEquals(1, presses)
            assertEquals(1, navigation)
        }

        field.performTouchInput { click() }
        chrome.performSemanticsAction(SemanticsActions.OnClick) { it() }
        compose.runOnIdle { assertEquals(2, navigation) }
    }
}
