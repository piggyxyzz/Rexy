package com.rex.rexy.feature.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.ui.theme.RexyTheme

private enum class OnboardingPage(val headline: String, val detail: String) {
    Welcome(
        "Welcome to Rexy.",
        "Allow access to music on your device. By default, Rexy sends song details online for lyrics, " +
            "metadata and artist photos. Choose “Not now” to turn off lookups in Settings first."
    ),
    Preparing("Welcome to Rexy.", "Finding your music…"),
    ScanFailed("Music unavailable", "Rexy couldn’t read your music library. You can try again or continue to Home.")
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

    val colors = MaterialTheme.colorScheme
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(240)) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center
    ) {
        val compact = maxHeight < 560.dp || maxWidth < 360.dp
        val markSize = if (compact) 76.dp else 100.dp
        val mark = if (colors.background.luminance() < 0.5f) {
            R.drawable.rexy_mark_white
        } else {
            R.drawable.rexy_mark_black
        }
        Column(
            modifier = Modifier
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .padding(horizontal = if (compact) 20.dp else 28.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier.graphicsLayer {
                    alpha = 0.65f + 0.35f * entrance.value
                    translationY = 8.dp.toPx() * (1f - entrance.value)
                },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // The adaptive icon has a 45-unit mark centered in a 108-unit viewport.
                Box(Modifier.height(markSize), contentAlignment = Alignment.Center) {
                    Image(
                        painter = painterResource(mark),
                        contentDescription = null,
                        modifier = Modifier.requiredSize(markSize * (108f / 45f))
                    )
                }
                Spacer(Modifier.height(if (compact) 20.dp else 28.dp))
                Text(
                    text = page.headline,
                    modifier = Modifier.semantics { heading() },
                    style = if (compact) MaterialTheme.typography.headlineMedium
                        else MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold,
                    color = colors.onBackground,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = page.detail,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            // Reserve the action area while scanning to keep the mark in place.
            Column(
                modifier = Modifier.padding(top = if (compact) 24.dp else 36.dp).heightIn(min = 108.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (page) {
                    OnboardingPage.Welcome -> {
                        val enabled = active && !requestingPermission
                        OnboardingAction("Allow music access", enabled, onAllowMusic)
                        SecondaryAction("Not now", enabled, onSkip)
                    }
                    OnboardingPage.Preparing -> Unit
                    OnboardingPage.ScanFailed -> {
                        OnboardingAction("Try again", active, onRetry)
                        SecondaryAction("Continue to Home", active, onSkip)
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
            .background(MaterialTheme.colorScheme.primary)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimary,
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
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Preview(name = "Welcome · Dark", widthDp = 360, heightDp = 780)
@Composable
private fun WelcomePreview() = OnboardingPreview(OnboardingStage.Welcome, dark = true)

@Preview(name = "Welcome · Compact", widthDp = 320, heightDp = 640)
@Composable
private fun CompactWelcomePreview() = OnboardingPreview(OnboardingStage.Welcome, dark = false)

@Preview(name = "Preparing · Dark", widthDp = 360, heightDp = 780)
@Composable
private fun PreparingPreview() = OnboardingPreview(OnboardingStage.Preparing, dark = true)

@Composable
private fun OnboardingPreview(stage: OnboardingStage, dark: Boolean) {
    RexyTheme(darkTheme = dark) {
        RexyOnboarding(stage, false, false, {}, {}, {})
    }
}
