package com.rex.rexy.data.local

import android.content.ComponentCallbacks2
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ArtworkPipelineTest {
    @Test fun processRestartReadsPersistentThumbnail() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val fixture = File(app.cacheDir, "restart-cover-fixture.mp3")
        val reopening = fixture.isFile
        if (!reopening) {
            instrumentation.context.assets.open("artwork/with-cover.mp3").use { input ->
                fixture.outputStream().use { input.copyTo(it) }
            }
        }
        LocalArtworkReader.diskSizeBytes(app)
        val before = LocalArtworkReader.diagnostics()
        val bitmap = LocalArtworkReader.load(app, LocalArtworkReader.Source(Uri.fromFile(fixture), null), 256)
        assertNotNull(bitmap)
        if (reopening) {
            val after = LocalArtworkReader.diagnostics()
            assertEquals(before[LocalArtworkReader.Diagnostic.Extraction], after[LocalArtworkReader.Diagnostic.Extraction])
            assertEquals(before.getValue(LocalArtworkReader.Diagnostic.DiskHit) + 1L, after[LocalArtworkReader.Diagnostic.DiskHit])
        }
    }

    @Suppress("DEPRECATION")
    @Test fun fullSizeEmbeddedArtworkIsReusableFromDiskAfterPublication() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        val fixture = File.createTempFile("full-size-cover-", ".mp3", app.cacheDir)
        try {
            instrumentation.context.assets.open("artwork/with-cover.mp3").use { input ->
                fixture.outputStream().use { input.copyTo(it) }
            }
            val source = LocalArtworkReader.Source(Uri.fromFile(fixture), null)
            val disk = File(app.cacheDir, "artwork-thumbnails-v1")
            val previousEntries = disk.list().orEmpty().toSet()
            val first = checkNotNull(LocalArtworkReader.load(app, source, 1024))
            assertNotNull(LocalArtworkReader.cached(source, 1024))

            withTimeout(5_000) {
                while (disk.list().orEmpty().none { it !in previousEntries && it.endsWith("-1024.webp") }) {
                    delay(20)
                }
            }

            LocalArtworkReader.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            assertNull(LocalArtworkReader.cached(source, 1024))
            val before = LocalArtworkReader.diagnostics().getValue(LocalArtworkReader.Diagnostic.DiskHit)
            val reopened = checkNotNull(LocalArtworkReader.load(app, source, 1024))
            assertEquals(first.width, reopened.width)
            assertEquals(first.height, reopened.height)
            assertEquals(before + 1, LocalArtworkReader.diagnostics().getValue(LocalArtworkReader.Diagnostic.DiskHit))
        } finally {
            fixture.delete()
        }
    }

    @Suppress("DEPRECATION")
    @Test fun tiersMemoryPressureDiskReuseRevisionsAndMissingArtwork() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext
        fun copyFixture(name: String): File = File.createTempFile("cover-test-", ".mp3", app.cacheDir).also { file ->
            instrumentation.context.assets.open("artwork/$name").use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
        }
        val cover = copyFixture("with-cover.mp3")
        val empty = copyFixture("without-cover.mp3")
        val source = LocalArtworkReader.Source(Uri.fromFile(cover), null)
        val missing = LocalArtworkReader.Source(Uri.fromFile(empty), null)
        fun count(event: LocalArtworkReader.Diagnostic) = LocalArtworkReader.diagnostics().getValue(event)
        try {
            val image = checkNotNull(LocalArtworkReader.load(app, source, 128))
            assertEquals(128, image.width)
            assertEquals(64, image.height)
            val before = count(LocalArtworkReader.Diagnostic.MemoryHit)
            assertNotNull(LocalArtworkReader.cached(source, 128))
            assertTrue(count(LocalArtworkReader.Diagnostic.MemoryHit) > before)
            val song = LocalSong(1, "Test", "Test", 400, source.uri)
            val tint = ArtworkColorRepository.load(app, song)
            assertNotNull(tint)
            val analyses = count(LocalArtworkReader.Diagnostic.AccentAnalysis)
            val extractions = count(LocalArtworkReader.Diagnostic.Extraction)
            LocalArtworkReader.trimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            assertNull(LocalArtworkReader.cached(source, 128))
            assertEquals(tint, ArtworkColorRepository.load(app, song))
            assertEquals(analyses, count(LocalArtworkReader.Diagnostic.AccentAnalysis))
            assertNotNull(LocalArtworkReader.load(app, source, 128))
            assertEquals(extractions, count(LocalArtworkReader.Diagnostic.Extraction))
            assertTrue(count(LocalArtworkReader.Diagnostic.DiskHit) > 0L)

            assertNull(LocalArtworkReader.load(app, missing, 128))
            val missingExtractions = count(LocalArtworkReader.Diagnostic.Extraction)
            assertNull(LocalArtworkReader.load(app, missing, 512))
            assertEquals(missingExtractions, count(LocalArtworkReader.Diagnostic.Extraction))

            empty.copyTo(cover, overwrite = true)
            LocalArtworkReader.invalidateSources()
            assertNotEquals(source, LocalArtworkReader.resolve(app, source))
            assertNull(LocalArtworkReader.load(app, source, 128))
        } finally {
            cover.delete()
            empty.delete()
        }
    }
}
