package com.rex.rexy.data.local

import android.net.Uri
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.ui.components.LocalSongArtwork
import com.rex.rexy.ui.theme.RexyTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ArtworkReuseUiTest {
    @get:Rule val compose = createComposeRule()

    @Test fun returningToLoadedArtworkAndSwitchingSongsKeepsArtworkAssociatedWithItsSource() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        fun fixture(id: Long, name: String): Pair<File, LocalSong> {
            val file = File.createTempFile("ui-song-", ".mp3", app.cacheDir)
            instrumentation.context.assets.open("artwork/$name").use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
            return file to LocalSong(id, name, "Fixture", 400, Uri.fromFile(file))
        }
        val (coveredFile, covered) = fixture(1L, "with-cover.mp3")
        val (blankFile, blank) = fixture(2L, "without-cover.mp3")
        try {
            runBlocking {
                LocalArtworkReader.load(app, LocalArtworkReader.Source(covered.uri, null), 128)
                LocalArtworkReader.load(app, LocalArtworkReader.Source(blank.uri, null), 128)
            }
            val displayed = mutableStateOf<LocalSong?>(covered)
            compose.setContent {
                RexyTheme {
                    displayed.value?.let {
                        LocalSongArtwork(it, 20.dp, Modifier.size(56.dp).testTag("album"), requestPixels = 128)
                    }
                }
            }
            fun centerPixel(): Color {
                val image = compose.onNodeWithTag("album").captureToImage().toPixelMap()
                return image[image.width / 3, image.height / 2]
            }
            val loaded = centerPixel()
            compose.runOnIdle { displayed.value = null }
            compose.onNodeWithTag("album").assertDoesNotExist()
            compose.runOnIdle { displayed.value = covered }
            assertEquals(loaded, centerPixel())
            compose.runOnIdle { displayed.value = blank }
            assertNotEquals(loaded, centerPixel())
            compose.runOnIdle { displayed.value = covered }
            assertEquals(loaded, centerPixel())
        } finally {
            coveredFile.delete()
            blankFile.delete()
        }
    }
}
