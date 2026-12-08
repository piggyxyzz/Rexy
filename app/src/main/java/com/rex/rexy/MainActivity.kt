package com.rex.rexy

import android.os.Build
import android.os.Bundle
import android.content.pm.ApplicationInfo
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import com.rex.rexy.ui.app.RexyApp
import com.rex.rexy.ui.theme.RexyTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import com.rex.rexy.data.settings.RexySettings
import androidx.compose.ui.Modifier
import android.media.AudioManager

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        // RexyApp owns icon contrast, including on configuration changes.
        WindowCompat.enableEdgeToEdge(window)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = true
        }

        val replayToken = if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            intent.getStringExtra("rexy.replayOnboarding")
        } else {
            null
        }

        setContent {
            val appearance by remember { RexySettings.observeAppearance(applicationContext) }
                .collectAsState(initial = remember { RexySettings.appearance(applicationContext) })
            val darkTheme = appearance.resolveDark(isSystemInDarkTheme())
            RexyTheme(darkTheme = darkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    // A new debug replay gets its own saved state, including after a process restart.
                    key(replayToken) {
                        RexyApp(
                            replayOnboarding = replayToken != null,
                            darkTheme = darkTheme,
                            appearance = appearance,
                            onAppearanceChange = { RexySettings.setAppearance(applicationContext, it) }
                        )
                    }
                }
            }
        }
    }
}