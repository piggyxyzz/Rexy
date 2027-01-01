package com.rex.rexy.feature.settings

import android.view.KeyEvent
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.espresso.Espresso
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.BuildConfig
import com.rex.rexy.data.settings.Appearance
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class SettingsInfoTest {
    @get:Rule
    val compose = createComposeRule(effectContext = object : MotionDurationScale {
        override val scaleFactor = 1f
    })

    private fun showSettings(dark: Boolean) {
        compose.setContent {
            RexyTheme(darkTheme = dark) {
                SettingsScreen(Appearance.System, {}, {}, {}, {})
            }
        }
    }

    @Test fun supportAndAboutShowActualInformationAndRestoreSettingsPosition() {
        showSettings(dark = false)

        val versionLabel = "Version ${BuildConfig.VERSION_NAME}"
        compose.onNodeWithText("Support Rexy").assertDoesNotExist()
        val feedback = compose.onNodeWithText("Send feedback")
        feedback.performScrollTo().performClick()
        compose.onNodeWithText("Report a bug").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()

        val releaseNotes = compose.onNode(hasText("What's new") and hasClickAction())
        releaseNotes.performScrollTo().performClick()
        compose.onNodeWithText(versionLabel).assertIsDisplayed()
        compose.onNodeWithText("Initial release").assertIsDisplayed()
        compose.onNodeWithText("The first public release of Rexy.").assertIsDisplayed()
        Espresso.pressBack()
        releaseNotes.assertIsDisplayed()

        compose.onNode(hasText("Privacy") and hasClickAction()).performScrollTo().performClick()
        compose.onNodeWithText("Rexy uses Android’s audio permission", substring = true).assertIsDisplayed()
        Espresso.pressBack()

        compose.onNode(hasText("Open-source licenses") and hasClickAction()).performScrollTo().performClick()
        openAndVerifyRexyLicense()
        Espresso.pressBack()
        compose.onNode(hasText("TagLib and Android wrapper") and hasClickAction()).performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("Rexy uses Kyant0", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        Espresso.pressBack()
        compose.onNode(hasText("Inter") and hasClickAction()).performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("The Inter Project Authors", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        Espresso.pressBack()
        compose.onNode(hasText("Apache License 2.0") and hasClickAction()).assertIsDisplayed()
        Espresso.pressBack()
        compose.onNode(hasText("Open-source licenses") and hasClickAction()).assertIsDisplayed()

        val credits = compose.onNode(hasText("Credits & acknowledgements") and hasClickAction())
        credits.performScrollTo().performClick()
        compose.onNodeWithText("Credits").assertIsDisplayed()
        Espresso.pressBack()
        credits.assertIsDisplayed()
    }

    @Test fun rexyLicenseOpensInDarkAppearance() {
        showSettings(dark = true)
        compose.onNode(hasText("Open-source licenses") and hasClickAction()).performScrollTo().performClick()
        openAndVerifyRexyLicense()
    }

    @Test fun thirdPartyNoticesOpenInLightAppearance() = verifyThirdPartyNotices(dark = false)

    @Test fun thirdPartyNoticesOpenInDarkAppearance() = verifyThirdPartyNotices(dark = true)

    @Test fun privacyDisclosuresInLightAppearance() = verifyPrivacy(dark = false)

    @Test fun privacyDisclosuresInDarkAppearance() = verifyPrivacy(dark = true)

    private fun verifyPrivacy(dark: Boolean) {
        showSettings(dark)
        compose.onNode(hasText("Privacy") and hasClickAction()).performScrollTo().performClick()
        val list = compose.onNode(hasScrollToIndexAction())
        for (text in listOf("back up or transfer only", "without encryption", "paired Rexy Connect computer",
            "All three lookups are on by default", "Looks up lyrics", "Find metadata sends",
            "Wikidata receives", "IP address")) {
            val match = hasText(text, substring = true)
            list.performScrollToNode(match)
            compose.onNode(match).assertIsDisplayed()
        }
        Espresso.pressBack()
        compose.onNode(hasText("Privacy") and hasClickAction()).assertIsDisplayed()
    }

    private fun verifyThirdPartyNotices(dark: Boolean) {
        showSettings(dark)
        compose.onNode(hasText("Open-source licenses") and hasClickAction()).performScrollTo().performClick()
        val notices = compose.onNode(hasText("Third-party notices") and hasClickAction())
        notices.performScrollTo().performClick()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("third-party notices", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val startup = hasText("Bionic arm64 assembly definitions", substring = true)
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(startup)
        compose.onNode(startup).assertIsDisplayed()
        Espresso.pressBack()
        notices.performScrollTo().assertIsDisplayed()
    }

    private fun openAndVerifyRexyLicense() {
        compose.onNode(hasText("GNU General Public License v3.0 only (GPL-3.0-only)") and hasClickAction())
            .performClick()
        compose.onNodeWithText("Rexy license").assertIsDisplayed()
        compose.waitUntil(5000) {
            compose.onAllNodesWithText("GNU GENERAL PUBLIC LICENSE", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun onlySevenConsecutiveVersionTapsOpenTheHiddenSheet() {
        showSettings(dark = true)
        val version = compose.onNodeWithText("Version ${BuildConfig.VERSION_NAME}")
        val close = compose.onNodeWithContentDescription("Dismiss sheet")
        version.performScrollTo().performTouchInput { repeat(6) { click() } }
        close.assertDoesNotExist()

        compose.onNodeWithText("Made for the love of music.").performScrollTo().performTouchInput { click() }
        version.performTouchInput { click() }
        close.assertDoesNotExist()
        version.performTouchInput { repeat(6) { click() } }
        close.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            compose.mainClock.advanceTimeBy(1_000)
            compose.onNodeWithText("That's the version number.").assertIsDisplayed()
            compose.onNodeWithText("It tells you the version.").assertDoesNotExist()
            val closeBounds = close.fetchSemanticsNode().boundsInRoot

            compose.mainClock.advanceTimeBy(7_000)
            compose.onNodeWithText("Anyway...").assertIsDisplayed()
            compose.onNodeWithText("You're not supposed to be here.").assertDoesNotExist()

            compose.mainClock.advanceTimeBy(1_400)
            compose.onNodeWithText("You're not supposed to be here.").assertDoesNotExist()

            compose.mainClock.advanceTimeBy(2_000)
            compose.onNodeWithText("You're not supposed to be here.").assertIsDisplayed()
            assertEquals(closeBounds, close.fetchSemanticsNode().boundsInRoot)
            compose.onNodeWithText("That's the version number.").assertIsDisplayed()
            compose.onNodeWithText("It tells you the version.").assertIsDisplayed()
            compose.onNodeWithText("Remarkable technology, really.").assertIsDisplayed()
            compose.onNodeWithText("Anyway...").assertIsDisplayed()
        } finally {
            compose.mainClock.autoAdvance = true
        }
        close.performClick()
        close.assertDoesNotExist()
        version.performTouchInput { click() }
        close.assertDoesNotExist()
        version.performTouchInput { repeat(6) { click() } }
        close.assertIsDisplayed()
        compose.onNodeWithText("You're not supposed to be here.").assertDoesNotExist()
        // The dialog owns window focus while the activity stays in Espresso's root list.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        close.assertDoesNotExist()
    }

    @Test fun supportAcceptsOnlyConfiguredHttpsDestinations() {
        assertNull(configuredSupportUrl(""))
        assertNull(configuredSupportUrl("https://"))
        assertNull(configuredSupportUrl("http://example.org/support"))
        assertNull(configuredSupportUrl("https://account@example.org/support"))
        assertEquals("https://example.org/support", configuredSupportUrl(" https://example.org/support "))
    }
}
