package com.rex.rexy.feature.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.settings.LauncherIcon
import com.rex.rexy.data.settings.LauncherIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun LauncherIconOptions() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<LauncherIcon?>(null) }
    var switching by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        selected = withContext(Dispatchers.IO) { LauncherIcons.current(context) }
    }

    Text(
        "App icon",
        modifier = Modifier.padding(start = 16.dp, top = 6.dp).semantics { heading() },
        style = MaterialTheme.typography.titleSmall
    )
    SettingsPreviewOptions(
        options = LauncherIcon.entries,
        selected = selected,
        label = { it.name },
        enabled = selected != null && !switching,
        onSelect = { icon ->
            if (selected != icon && !switching) {
                switching = true
                failed = false
                scope.launch {
                    val changed = withContext(Dispatchers.IO) { LauncherIcons.select(context, icon) }
                    if (changed) selected = icon
                    failed = !changed
                    switching = false
                }
            }
        }
    ) { option ->
        val resources = LocalResources.current
        val theme = context.theme
        val drawable = remember(resources, LocalConfiguration.current, theme, option) {
            resources.getDrawable(option.icon, theme)?.mutate()
        }
        Canvas(Modifier.size(40.dp)) {
            drawIntoCanvas { canvas ->
                drawable?.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
                drawable?.draw(canvas.nativeCanvas)
            }
        }
    }
    if (failed) {
        Text(
            "Couldn’t change the app icon. Try again.",
            modifier = Modifier.padding(horizontal = 16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
    }
}
