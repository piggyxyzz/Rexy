package com.rex.rexy.feature.settings

import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rex.rexy.BuildConfig

@Composable
internal fun SettingsFooter(entry: VersionEntryGesture, onUnlock: () -> Unit) {
    val view = LocalView.current
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("rexy.", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Box(
            Modifier.heightIn(min = 48.dp)
                .onGloballyPositioned(entry::positionVersion)
                .clickable(interactionSource = null, indication = null) {
                    if (entry.tap(SystemClock.uptimeMillis())) {
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        onUnlock()
                    }
                }.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
        }
        Text("Made for the love of music.", style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

internal class VersionEntryGesture {
    private var root: LayoutCoordinates? = null
    private var version: LayoutCoordinates? = null
    private var count = 0
    private var lastTap: Long? = null

    fun positionVersion(coordinates: LayoutCoordinates) {
        version = coordinates
    }

    fun resetOutsideVersion(): Modifier = Modifier.onGloballyPositioned { root = it }.pointerInput(this) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val position = root?.takeIf { it.isAttached }?.localToRoot(down.position)
            val bounds = version?.takeIf { it.isAttached }?.boundsInRoot()
            if (position == null || bounds?.contains(position) != true) reset()
        }
    }

    fun tap(now: Long): Boolean {
        if (lastTap?.let { now - it > 2_000L } == true) reset()
        lastTap = now
        if (++count < 7) return false
        reset()
        return true
    }

    private fun reset() {
        count = 0
        lastTap = null
    }
}
