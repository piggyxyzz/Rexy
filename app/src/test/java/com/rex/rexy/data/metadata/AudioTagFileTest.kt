package com.rex.rexy.data.metadata

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AudioTagFileTest {
    private val edit = AudioTagEdit("Title", "Artist", album = null, year = null, recording = null)

    @Test fun distinguishesUntouchedFieldsFromBlankEdits() {
        val required = mapOf("TITLE" to "Title", "ARTIST" to "Artist")
        assertEquals(required, edit.properties())
        assertEquals(required + ("ALBUM" to ""), edit.copy(album = "  ").properties())
        assertEquals(required + ("DATE" to ""), edit.copy(year = "").properties())
    }

    @Test fun untouchedTitleAndArtistAreNotNormalizedWhenClearingAlbum() {
        val initial = mapOf("TITLE" to listOf(" Title "), "ARTIST" to listOf(" Artist ", "Guest"))
        val changes = edit.copy(title = " Title ", artist = " Artist ", album = "", expectedFields = initial)
        assertEquals(mapOf("ALBUM" to ""), changes.properties())
    }

    @Test fun readbackRejectsEvenAnEmptyTagWhenRemovalWasRequested() {
        val expected = edit.properties().mapValues { listOf(it.value) }
        for (key in listOf("ALBUM", "DATE")) {
            for (values in listOf(listOf("2021"), listOf(""), emptyList())) {
                assertThrows(TagEditException::class.java) {
                    verifyAudioTags(expected, expected + (key to values))
                }
            }
        }
    }
}
