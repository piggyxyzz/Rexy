package com.rex.rexy.ui.player

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.espresso.Espresso.pressBack
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.kyant.taglib.TagLib
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.lyrics.LyricLine
import com.rex.rexy.data.metadata.MetadataCorrectionTest
import com.rex.rexy.data.metadata.withTagFile
import com.rex.rexy.ui.theme.RexyTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class LyricSharingTest {
    @get:Rule val compose = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun syncedLyricsShareFromBothMenusAndKeepSaveMoment() {
        val file = lyricFixture("[00:01.000]First lyric\n[00:03.000]Second lyric\n[00:05.000]Third lyric")
        try {
            val clock = mutableLongStateOf(3_000L)
            var seek: Long? = null
            var moment: MomentSelection? = null
            showLyrics(file, dark = true, clock, onSeek = { seek = it }, onSaveMoment = { moment = it })
            waitForText("Second lyric")
            compose.onNodeWithText("Second lyric").performTouchInput { longClick() }
            tap("Save moment")
            compose.runOnIdle {
                assertEquals(MomentSelection(3_000L, "Second lyric"), moment)
                assertNull(seek)
            }

            compose.onNodeWithContentDescription("Lyrics options").performClick()
            tap("Share lyrics")
            compose.onNodeWithText("Second lyric").assertIsSelected()
            val cancelBounds = compose.onNodeWithText("Cancel").fetchSemanticsNode().boundsInRoot
            val lyricBounds = compose.onNodeWithText("Second lyric").fetchSemanticsNode().boundsInRoot
            assertTrue(cancelBounds.bottom <= lyricBounds.top)
            compose.runOnIdle { clock.longValue = 5_000L }
            compose.onNodeWithText("Second lyric").assertIsSelected()
            tap("Third lyric")
            compose.onNodeWithText("Third lyric").assertIsSelected()
            compose.onNodeWithText("Cancel").assertIsDisplayed()
            compose.runOnIdle { assertNull(seek) }
            tap("Continue")
            waitForText("Share image")
            compose.onNodeWithContentDescription("Second lyric\nThird lyric").assertExists()
            pressBack()
            waitForText("Continue")
            compose.onNodeWithText("Second lyric").assertIsSelected()
            compose.onNodeWithText("Third lyric").assertIsSelected()
            pressBack()
            compose.onNodeWithContentDescription("Lyrics options").assertExists()

            compose.onNodeWithText("Third lyric").performTouchInput { longClick() }
            tap("Share lyrics")
            compose.onNodeWithText("Third lyric").assertIsSelected()
            tap("Cancel")
            tap("Third lyric")
            compose.runOnIdle { assertEquals(5_000L, seek) }
        } finally {
            file.delete()
        }
    }

    @Test
    fun plainLyricsShareInLightTheme() {
        val file = lyricFixture("First lyric\nSecond lyric\nThird lyric")
        try {
            showLyrics(file, dark = false)
            waitForText("Unsynchronized lyrics")
            compose.onNodeWithText("Second lyric").performTouchInput { longClick() }
            tap("Share lyrics")
            compose.onNodeWithText("Second lyric").assertIsSelected()
            tap("Continue")
            waitForText("Format")
            tap("Minimal")
            compose.onNodeWithContentDescription("Portrait 4:5").performClick()
            compose.onNodeWithContentDescription("Second lyric").assertIsDisplayed()
            compose.onNodeWithContentDescription("Dismiss sheet").performClick()
            waitForText("Continue")
            compose.onNodeWithText("Second lyric").assertIsSelected()
        } finally {
            file.delete()
        }
    }

    @Test
    fun overflowMenuLayoutInLight() = checkOverflowMenu(dark = false)

    @Test
    fun importMenuReplacesMainMenuAndReturnsWithBack() = checkOverflowMenu(dark = true)

    private fun checkOverflowMenu(dark: Boolean) {
        val file = lyricFixture("[00:01.000]First lyric")
        try {
            showLyrics(file, dark)
            waitForText("First lyric")
            compose.onNodeWithContentDescription("Lyrics options").performClick()
            for (label in listOf("Choose lyrics source", "Adjust synchronization", "Edit synchronization")) {
                val text = compose.onNodeWithText(label, useUnmergedTree = true).assertIsDisplayed()
                val layouts = mutableListOf<TextLayoutResult>()
                text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                val layout = layouts.single()
                assertEquals("$label line count", 1, layout.lineCount)
                assertEquals("$label character count", label.length, layout.getLineEnd(0))
                assertTrue("$label fits its text column", layout.getLineRight(0) <= layout.size.width + 1f)
            }
            val adjustment = compose.onNodeWithText("Adjust synchronization", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            val offset = compose.onNodeWithText("0.0 s", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals(adjustment.left, offset.left, 0.5f)
            assertTrue(offset.top >= adjustment.bottom)

            tap("Import lyrics")
            compose.onNodeWithText("Choose file").assertIsDisplayed()
            compose.onNodeWithText("Paste lyrics").assertIsDisplayed()
            compose.onNodeWithText("Share lyrics").assertDoesNotExist()
            tap("Back")
            compose.onNodeWithText("Import lyrics").assertIsDisplayed()
            compose.onNodeWithText("Choose file").assertDoesNotExist()
        } finally {
            file.delete()
        }
    }

    @Test
    fun syncedLyricContextMenuDisablesUnavailableSharingButKeepsSaveMoment() {
        compose.setContent {
            RexyTheme {
                SyncedLyrics(
                    lines = listOf(LyricLine(1_000L, "First lyric")),
                    positionMs = { 1_000L },
                    onSeek = {},
                    captureMoment = { MomentSelection(it.timeMs, it.text) },
                    onSaveMoment = {},
                    onShare = { error("Disabled sharing invoked") },
                    shareEnabled = false,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        compose.onNodeWithText("First lyric").performTouchInput { longClick() }
        compose.onNodeWithText("Share lyrics").assertIsNotEnabled()
        compose.onNodeWithText("Save moment").performClick()
    }

    @Test
    fun plainLyricContextMenuDisablesUnavailableSharing() {
        compose.setContent {
            RexyTheme {
                PlainLyrics(
                    text = "First lyric",
                    panelTint = rememberUpdatedState(MaterialTheme.colorScheme.surface),
                    shareSelection = null,
                    onShare = { error("Disabled sharing invoked") },
                    onSelectLine = {},
                    shareEnabled = false
                )
            }
        }
        compose.onNodeWithText("First lyric").performTouchInput { longClick() }
        compose.onNodeWithText("Share lyrics").assertIsNotEnabled()
    }

    @Test
    fun photoPickerCancellationAndSelectionThenAndroidShareDispatch() {
        val file = lyricFixture("First lyric\nSecond lyric")
        val directory = File(app.cacheDir, "lyric-shares").apply { mkdirs() }
        val photo = File.createTempFile("test-photo-", ".png", directory)
        val bitmap = Bitmap.createBitmap(550, 700, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.MAGENTA)
            photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.lyrics-share", photo)
        val pickerLaunches = AtomicInteger()
        val chooser = AtomicReference<Intent>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val monitor = object : Instrumentation.ActivityMonitor() {
            override fun onStartActivity(intent: Intent): Instrumentation.ActivityResult? {
                if (intent.action == Intent.ACTION_CHOOSER) {
                    chooser.set(intent)
                    return null
                }
                if (intent.type == "image/*") {
                    return if (pickerLaunches.incrementAndGet() == 1) {
                        null
                    } else {
                        Instrumentation.ActivityResult(Activity.RESULT_OK, Intent().setData(uri))
                    }
                }
                return null
            }
        }
        instrumentation.addMonitor(monitor)
        try {
            showLyrics(file, dark = true)
            waitForText("First lyric")
            compose.onNodeWithContentDescription("Lyrics options").performClick()
            tap("Share lyrics")
            tap("Continue")
            waitForText("Share image")
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Artwork") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            tap("Artwork")
            compose.onNodeWithText("Artwork").assertIsSelected()
            tap("Adaptive")
            tap("Custom")
            compose.waitUntil(5_000) { pickerLaunches.get() == 1 && systemUiVisible() }
            dismissSystemUi()
            compose.onNodeWithText("Custom").assertIsNotSelected()
            tap("Custom")
            waitForText("Change photo")
            compose.onNodeWithText("Custom").assertIsSelected()
            tap("Adjust image")
            compose.onNodeWithText("Blur").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("Blur").assertIsSelected()
            tap("Share image")
            tap("I have permission")
            compose.waitUntil(10_000) { chooser.get() != null && systemUiVisible() }
            dismissSystemUi()
            @Suppress("DEPRECATION")
            val share = requireNotNull(chooser.get().getParcelableExtra<Intent>(Intent.EXTRA_INTENT))
            assertEquals(Intent.ACTION_SEND, share.action)
            assertEquals("image/png", share.type)
            val cardUri = share.clipData!!.getItemAt(0).uri
            assertEquals("${app.packageName}.lyrics-share", cardUri.authority)
            app.contentResolver.delete(cardUri, null, null)
        } finally {
            instrumentation.removeMonitor(monitor)
            photo.delete()
            file.delete()
        }
    }

    @Test
    fun pngPreservesCardPixelsAndUsesReadOnlyContentUri() = runBlocking {
        val source = Bitmap.createBitmap(620, 850, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        val photo = LyricShareImage.prepare(source)
        val excerpt = "A very long lyric with four distinct lines ".repeat(10) + "\nSecond line\n\nThird line\nLast line"
        val palette = LyricCardPalette(Color.BLACK, Color.DKGRAY, Color.WHITE)
        for (ratio in LyricCardRatio.entries) {
            val text = LyricCardText.prepare(app, "Song", "Artist", excerpt, ratio, palette.foreground)
            assertEquals(excerpt.length, text.lyrics.getLineEnd(text.lyrics.lineCount - 1))
            assertTrue(text.lyrics.height <= ratio.height - 386)
            for (background in LyricCardBackground.entries) {
                val image = when (background) {
                    LyricCardBackground.Artwork -> photo.original
                    LyricCardBackground.Custom -> photo.blurred
                    else -> null
                }
                val card = LyricShareCard(ratio, text, null, image, LyricImageCrop(2f, 0.7f, -0.3f), 0.62f, palette)
                val intent = lyricShareIntent(app, card)
                val uri = intent.clipData!!.getItemAt(0).uri
                assertEquals("content", uri.scheme)
                assertEquals("${app.packageName}.lyrics-share", uri.authority)
                assertEquals("image/png", intent.type)
                assertTrue(intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
                assertEquals(0, intent.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                val png = app.contentResolver.openInputStream(uri)!!.use { requireNotNull(BitmapFactory.decodeStream(it)) }
                val expected = Bitmap.createBitmap(LYRIC_CARD_WIDTH, ratio.height, Bitmap.Config.ARGB_8888)
                try {
                    card.draw(Canvas(expected))
                    assertEquals(0, Color.alpha(png.getPixel(0, 0)))
                    assertEquals(255, Color.alpha(png.getPixel(LYRIC_CARD_WIDTH / 2, ratio.height / 2)))
                    assertTrue(expected.sameAs(png))
                    if (background == LyricCardBackground.Custom) {
                        val picked = readLyricShareImage(app, uri)
                        assertEquals(LYRIC_CARD_WIDTH, picked.original.width)
                        assertEquals(ratio.height, picked.original.height)
                        picked.original.recycle()
                        picked.blurred.recycle()
                    }
                } finally {
                    png.recycle()
                    expected.recycle()
                    app.contentResolver.delete(uri, null, null)
                }
            }
        }
    }

    private fun lyricFixture(lyrics: String): File =
        MetadataCorrectionTest.fixture(app, "mp3").also { file ->
            withTagFile(app, Uri.fromFile(file), "rw") { fd ->
                assertTrue(TagLib.savePropertyMap(fd, hashMapOf("LYRICS" to arrayOf(lyrics))))
            }
        }

    private fun showLyrics(
        file: File,
        dark: Boolean,
        clock: androidx.compose.runtime.MutableLongState = mutableLongStateOf(0L),
        onSeek: (Long) -> Unit = {},
        onSaveMoment: (MomentSelection) -> Unit = {}
    ) {
        val song = LocalSong(-1, "Sharing test", "Rexy", 30_000L, Uri.fromFile(file))
        compose.setContent {
            RexyTheme(darkTheme = dark) {
                RexyLyrics(
                    song = song,
                    panelTint = rememberUpdatedState(MaterialTheme.colorScheme.surface),
                    playbackPosition = clock,
                    isOpen = true,
                    durationMs = song.durationMs,
                    onSeek = onSeek,
                    isPlaying = true,
                    onTogglePlayback = { error("Sharing changed playback") },
                    readPosition = { clock.longValue },
                    onSaveMoment = onSaveMoment,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }

    private fun dismissSystemUi() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand("input keyevent KEYCODE_BACK"))
            .use { it.readBytes() }
        compose.waitUntil(5_000) {
            automation.rootInActiveWindow?.packageName?.toString() == app.packageName
        }
    }

    private fun systemUiVisible(): Boolean =
        InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow
            ?.packageName?.toString()?.let { it != app.packageName } == true

    private fun tap(text: String) = compose.onNodeWithText(text).performClick()

    private fun waitForText(text: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
