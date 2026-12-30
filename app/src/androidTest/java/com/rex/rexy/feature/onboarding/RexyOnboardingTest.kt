package com.rex.rexy.feature.onboarding

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RexyOnboardingTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun oneScreenWelcomeAndSkipDoNotRequestMusicPermission() {
        val stage = mutableStateOf(OnboardingStage.Welcome)
        var requests = 0
        var skipped = false
        compose.setContent {
            RexyTheme(darkTheme = false) {
                RexyOnboarding(
                    stage = stage.value,
                    readFailed = false,
                    requestingPermission = false,
                    onAllowMusic = { requests++ },
                    onSkip = { skipped = true },
                    onRetry = {}
                )
            }
        }

        compose.onNodeWithText("Welcome to Rexy.").assertIsDisplayed()
        compose.onNodeWithText("Allow music access").assertIsDisplayed()
        compose.onNodeWithText("By default, Rexy sends song details online", substring = true).assertIsDisplayed()
        compose.onNodeWithText("turn off lookups in Settings first", substring = true).assertIsDisplayed()
        compose.onNodeWithText("No ads. No accounts. Just music.").assertDoesNotExist()
        compose.onNodeWithText("Midnight in Violet").assertDoesNotExist()
        compose.onNodeWithText("Get started").assertDoesNotExist()
        compose.onNodeWithText("Not now").performClick()
        compose.runOnIdle {
            assertEquals(0, requests)
            assertEquals(true, skipped)
        }
    }

    @Test
    fun pendingPermissionDisablesBothActions() {
        compose.setContent {
            RexyTheme {
                RexyOnboarding(
                    stage = OnboardingStage.MusicAccess,
                    readFailed = false,
                    requestingPermission = true,
                    onAllowMusic = {},
                    onSkip = {},
                    onRetry = {}
                )
            }
        }
        compose.onNodeWithText("Allow music access").assertIsNotEnabled()
        compose.onNodeWithText("Not now").assertIsNotEnabled()
    }

    @Test
    fun allowRequestsPermissionOnlyOnClickAndScanFailureOffersRecovery() {
        val stage = mutableStateOf(OnboardingStage.Welcome)
        val failure = mutableStateOf(false)
        var requests = 0
        var retried = false
        compose.setContent {
            RexyTheme(darkTheme = true) {
                RexyOnboarding(
                    stage = stage.value,
                    readFailed = failure.value,
                    requestingPermission = false,
                    onAllowMusic = { requests++ },
                    onSkip = {},
                    onRetry = { retried = true }
                )
            }
        }

        compose.onNodeWithText("Allow music access").performClick()
        compose.runOnIdle {
            assertEquals(1, requests)
            stage.value = OnboardingStage.Preparing
        }
        compose.onNodeWithText("Finding your music…").assertIsDisplayed()
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.runOnIdle { failure.value = true }
        compose.onNodeWithText("Try again").performClick()
        compose.runOnIdle { assertEquals(true, retried) }
        compose.onNodeWithText("Continue to Home").assertIsDisplayed()
    }
}
