package com.rex.rexy.data.metadata

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.kyant.taglib.TagLib
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.stableKey
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
@SdkSuppress(minSdkVersion = 29)
class OptionalTagClearingTest(private val extension: String) {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun clearAlbumOnly() = checkRemoval(setOf("ALBUM"))

    @Test fun clearYearOnly() = checkRemoval(setOf("DATE"))

    @Test fun clearAlbumAndYear() = checkRemoval(setOf("ALBUM", "DATE"))

    @Test fun clearAlreadyAbsentFields() = checkRemoval(setOf("ALBUM", "DATE"), date = null, hasAlbum = false)

    @Test fun clearAlbumKeepsCompleteDate() = checkRemoval(setOf("ALBUM"), date = "2021-07-16")

    private fun checkRemoval(clear: Set<String>, date: String? = "2021", hasAlbum: Boolean = true) = runBlocking(Dispatchers.IO) {
        val uri = installTagFixture(app, extension, date, hasAlbum)
        try {
            val song = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(uri)))
            val before = readEmbeddedTags(app, uri)
            assertEquals(if (hasAlbum) listOf("Rexy fixture album") else null, before["ALBUM"])
            assertEquals(date?.let { listOf(it) }, before["DATE"])
            val pictures = withTagFile(app, uri, "r") { TagLib.getPictures(it) }
            assertTrue(pictures.isNotEmpty())
            val digest = audioDigest(app, uri)
            val edit = AudioTagEdit(before.getValue("TITLE").first(), before.getValue("ARTIST").first(),
                album = if ("ALBUM" in clear) "" else null, year = if ("DATE" in clear) "" else null,
                recording = null, expectedFields = editableFields(before))
            val saved = AudioTagEditor(app).save(song, edit) as AudioTagEditor.Result.Saved
            val after = readEmbeddedTags(app, uri)
            assertEquals("Saved $extension still contains cleared tags", emptyMap<String, List<String>>(),
                after.filterKeys { it in clear })
            assertEquals((before - clear).mapValues { it.value.distinct() }, after.mapValues { it.value.distinct() })
            assertArrayEquals(pictures, withTagFile(app, uri, "r") { TagLib.getPictures(it) })
            assertEquals(digest, audioDigest(app, uri))
            assertEquals(song.stableKey, saved.song.stableKey)
            assertEquals(song.stableKey, LocalSongReader.readById(app, song.id)?.stableKey)
        } finally {
            app.contentResolver.delete(uri, null, null)
        }
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun formats() = listOf("mp3", "flac", "m4a")
    }
}

internal fun installTagFixture(context: Context, extension: String, date: String?, hasAlbum: Boolean = true): Uri =
    MetadataCorrectionTest.installFixture(context, extension) { file ->
        val source = Uri.fromFile(file)
        val tags = withTagFile(context, source, "r") { TagLib.getMetadata(it, false)!! }.propertyMap
        tags["TITLE"] = arrayOf("  Optional tags ${UUID.randomUUID()}  ")
        if (!hasAlbum) tags.remove("ALBUM")
        if (date != null) tags["DATE"] = arrayOf(date)
        assertTrue(withTagFile(context, source, "rw") { TagLib.savePropertyMap(it, tags) })
    }
