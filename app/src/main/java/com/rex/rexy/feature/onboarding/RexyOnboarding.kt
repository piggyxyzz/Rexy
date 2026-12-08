package com.rex.rexy.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rex.rexy.ui.theme.RexyTheme

private val onboardingBackground = Color(0xFF101015)
private val onboardingForeground = Color(0xFFF5F2FA)
private val onboardingMuted = Color(0xFFB6B0C3)

private enum class OnboardingPage(val headline: String, val detail: String) {
    Welcome(
        "Meet Rexy.",
        "Your offline music player, with synced lyrics and space for your listening memories."
    ),
    Preparing("Making it yours.", "Finding your music…"),
    ScanFailed("Making it yours.", "Rexy couldn’t read your music library. You can try again or continue to Home.")
}

@Composable
internal fun RexyOnboarding(
    stage: OnboardingStage,
    readFailed: Boolean,
    requestingPermission: Boolean,
    onAllowMusic: () -> Unit,
    onSkip: () -> Unit,
    onRetry: () -> Unit,
    active: Boolean = true
) {
    val page = when (stage) {
        OnboardingStage.Welcome, OnboardingStage.MusicAccess -> OnboardingPage.Welcome
        OnboardingStage.Preparing -> if (readFailed) OnboardingPage.ScanFailed else OnboardingPage.Preparing
        OnboardingStage.Complete -> return
    }
    BackHandler(enabled = active && stage == OnboardingStage.Preparing) {
        onSkip()
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(onboardingBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        val compact = maxHeight < 650.dp || maxWidth < 360.dp
        val artworkHeight = minOf(
            maxHeight * if (compact) 0.38f else 0.45f,
            maxWidth * 0.88f,
            320.dp
        ).coerceAtLeast(112.dp)
        val horizontalPadding = if (compact) 20.dp else 28.dp
        val headingStyle = if (compact) MaterialTheme.typography.displaySmall
        else MaterialTheme.typography.displayMedium
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = horizontalPadding, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            FloatingMusicObjects(
                preparing = stage == OnboardingStage.Preparing,
                modifier = Modifier.fillMaxWidth().height(artworkHeight)
            )
            Spacer(Modifier.height(14.dp))
            AnimatedContent(
                targetState = page,
                modifier = Modifier.fillMaxWidth().heightIn(min = 230.dp),
                contentAlignment = Alignment.TopCenter,
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 28 })
                        .togetherWith(fadeOut(tween(150)))
                        .using(null)
                },
                label = "Onboarding copy"
            ) { displayedPage ->
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = displayedPage.headline,
                        style = headingStyle,
                        fontWeight = FontWeight.Bold,
                        color = onboardingForeground,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.semantics { heading() }
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = displayedPage.detail,
                        style = MaterialTheme.typography.bodyLarge,
                        color = onboardingMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 320.dp).semantics {
                            if (displayedPage == OnboardingPage.Preparing || displayedPage == OnboardingPage.ScanFailed) {
                                liveRegion = LiveRegionMode.Polite
                            }
                        }
                    )
                    Spacer(Modifier.height(22.dp))
                    val current = active && displayedPage == page
                    when (displayedPage) {
                        OnboardingPage.Welcome -> {
                            OnboardingAction("Allow music access", current && !requestingPermission, onAllowMusic)
                            SecondaryAction("Not now", current && !requestingPermission, onSkip)
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "No ads. No accounts. Just music.",
                                style = MaterialTheme.typography.bodySmall,
                                color = onboardingMuted,
                                textAlign = TextAlign.Center
                            )
                        }

                        OnboardingPage.Preparing -> Unit

                        OnboardingPage.ScanFailed -> {
                            OnboardingAction("Try again", current, onRetry)
                            SecondaryAction("Continue to Home", current, onSkip)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnboardingAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(onboardingForeground)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = onboardingBackground,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun SecondaryAction(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .padding(top = 4.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = onboardingMuted,
            textAlign = TextAlign.Center
        )
    }
}

@Preview(name = "Welcome · Dark", widthDp = 360, heightDp = 780)
@Composable
private fun WelcomePreview() = OnboardingPreview(OnboardingStage.Welcome, dark = true)

@Preview(name = "Welcome · Compact", widthDp = 320, heightDp = 640)
@Composable
private fun CompactWelcomePreview() = OnboardingPreview(OnboardingStage.Welcome, dark = true)

@Preview(name = "Preparing · Dark", widthDp = 360, heightDp = 780)
@Composable
private fun PreparingPreview() = OnboardingPreview(OnboardingStage.Preparing, dark = true)

@Composable
private fun OnboardingPreview(stage: OnboardingStage, dark: Boolean) {
    RexyTheme(darkTheme = dark) {
        RexyOnboarding(stage, false, false, {}, {}, {})
    }
}
