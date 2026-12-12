package com.rex.rexy.feature.settings

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.rex.rexy.BuildConfig
import com.rex.rexy.ui.theme.RexyTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SettingsFeedbackTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun eachCategoryOpensAnAddressedEmailDraft() {
        val open = mutableStateOf(true)
        val dark = mutableStateOf(false)
        var email: Intent? = null
        compose.setContent {
            val context = LocalContext.current
            val intercept = remember(context) {
                object : ContextWrapper(context) {
                    override fun startActivity(intent: Intent) { email = intent }
                }
            }
            CompositionLocalProvider(LocalContext provides intercept) {
                RexyTheme(darkTheme = dark.value) {
                    if (open.value) SettingsFeedbackSheet { open.value = false }
                }
            }
        }

        val categories = listOf(
            "Report a bug" to "Rexy bug report",
            "Suggest a feature" to "Rexy feature suggestion",
            "General feedback" to "Rexy general feedback"
        )
        for ((label, subject) in categories) {
            compose.onNodeWithText(label).performClick()
            compose.runOnIdle {
                val intent = requireNotNull(email)
                assertEquals(Intent.ACTION_SENDTO, intent.action)
                val uri = requireNotNull(intent.data)
                assertEquals("mailto", uri.scheme)
                val addressAndQuery = uri.encodedSchemeSpecificPart.split('?', limit = 2)
                assertEquals("rexy.piggyxyzz@gmail.com", addressAndQuery.first())
                val query = Uri.parse("https://localhost/?${addressAndQuery.last()}")
                assertEquals(subject, query.getQueryParameter("subject"))
                val expectedBody = if (label == "Report a bug") {
                    "Rexy version: ${BuildConfig.VERSION_NAME}\nAndroid version: ${Build.VERSION.RELEASE}\n" +
                        "Device model: ${Build.MODEL}\n\nDescribe the issue:\n\n"
                } else null
                assertEquals(expectedBody, query.getQueryParameter("body"))
                dark.value = true
                open.value = true
            }
        }
    }

    @Test
    fun offersCopyWhenNoEmailAppIsAvailable() {
        compose.setContent {
            val context = LocalContext.current
            val unavailable = remember(context) {
                object : ContextWrapper(context) {
                    override fun startActivity(intent: Intent) { throw ActivityNotFoundException() }
                }
            }
            CompositionLocalProvider(LocalContext provides unavailable) {
                RexyTheme { SettingsFeedbackSheet {} }
            }
        }

        compose.onNodeWithText("General feedback").performClick()
        compose.onNodeWithText("rexy.piggyxyzz@gmail.com").assertIsDisplayed()
        compose.onNodeWithText("Copy email address").assertIsDisplayed()
    }
}
