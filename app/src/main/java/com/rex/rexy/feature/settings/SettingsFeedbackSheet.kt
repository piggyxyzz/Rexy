package com.rex.rexy.feature.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.rex.rexy.BuildConfig
import com.rex.rexy.R
import com.rex.rexy.ui.player.RexyPlayerSheet

private const val FEEDBACK_ADDRESS = "rexy.piggyxyzz@gmail.com"

private enum class FeedbackCategory(val title: String, val subtitle: String, val subject: String) {
    Bug("Report a bug", "Describe something that isn’t working.", "Rexy bug report"),
    Feature("Suggest a feature", "Share an idea for Rexy.", "Rexy feature suggestion"),
    General("General feedback", "Tell us about your experience.", "Rexy general feedback");

    fun emailIntent(): Intent {
        val body = if (this == Bug) {
            """
            Rexy version: ${BuildConfig.VERSION_NAME}
            Android version: ${Build.VERSION.RELEASE}
            Device model: ${Build.MODEL}

            Describe the issue:
            """.trimIndent() + "\n\n"
        } else null
        val uri = buildString {
            append("mailto:").append(FEEDBACK_ADDRESS)
            append("?subject=").append(Uri.encode(subject))
            if (body != null) append("&body=").append(Uri.encode(body))
        }
        return Intent(Intent.ACTION_SENDTO, Uri.parse(uri))
    }
}

@Composable
internal fun SettingsFeedbackSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val panelTint = rememberUpdatedState(colors.surfaceContainerHigh)
    var emailUnavailable by rememberSaveable { mutableStateOf(false) }

    RexyPlayerSheet(
        title = "Send feedback",
        panelTint = panelTint,
        onDismiss = onDismiss,
        actions = { close ->
            TextButton(onClick = close) { Text("Cancel") }
            if (emailUnavailable) {
                Button(onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return@Button
                    clipboard.setPrimaryClip(ClipData.newPlainText("Rexy feedback email", FEEDBACK_ADDRESS))
                    if (Build.VERSION.SDK_INT < 33) {
                        Toast.makeText(context, "Email address copied", Toast.LENGTH_SHORT).show()
                    }
                    close()
                }) { Text("Copy email address") }
            }
        }
    ) { close ->
        if (emailUnavailable) {
            Text("No email app is available. Copy the address to send feedback another way.", color = colors.onSurfaceVariant)
            SelectionContainer {
                Text(FEEDBACK_ADDRESS, style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            SettingsPanel {
                Column {
                    FeedbackCategory.entries.forEachIndexed { index, category ->
                        if (index > 0) SettingsDivider()
                        SettingsNavigationRow(
                            icon = R.drawable.rexy_feedback_email,
                            title = category.title,
                            subtitle = category.subtitle,
                            onClick = {
                                try {
                                    context.startActivity(category.emailIntent())
                                    close()
                                } catch (_: ActivityNotFoundException) {
                                    emailUnavailable = true
                                } catch (_: SecurityException) {
                                    emailUnavailable = true
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
