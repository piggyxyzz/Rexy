package com.rex.rexy.feature.search

import android.content.ContentUris
import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.backup.RexyBackupExporter
import com.rex.rexy.data.backup.RexyBackupRestorer
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.LyricsEntry
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LyricsSyncDraft
import com.rex.rexy.data.metadata.MetadataCorrectionTest
import com.rex.rexy.ui.theme.RexyTheme
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class OfflineLyricsSearchTest {
    @get:Rule val compose = createComposeRule()
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val db = RexyDatabase.create(app)

    @Test fun eligibilityRequiresDistinctWordsAndTenNonSpaceCharacters() {
        listOf("ho", "the", "the night", "the THE the", "one two x",
            "one... two!!!", "a b c", "one ONE two").forEach {
            assertNull(it, LyricsPhrase.from(it))
        }
        listOf("one two four", "cold, blue sky", "Straße 夜の coast",
            "one two nine", "dont stop moving").forEach {
            assertNotNull(it, LyricsPhrase.from(it))
        }
    }

    @Test fun storedSourcesRefreshWhileSearchIsOpenIncludingAfterRestore() = runBlocking(Dispatchers.IO) {
        val media = MetadataCorrectionTest.installFixture(app, "mp3")
        val song = requireNotNull(LocalSongReader.readById(app, ContentUris.parseId(media)))
        val missing = LocalSong(2, "Absent synthetic track", "Fixture", 1000, Uri.EMPTY)
        val backup = File.createTempFile("lyric-search-", ".rexybackup", app.cacheDir)
        val snapshots = Channel<LyricsSearchIndex>(Channel.CONFLATED)
        val observer = launch {
            LyricsRepository.storedLyricsChanges(app, listOf(song, song.copy(id = 99))).collectLatest {
                snapshots.send(LyricsSearchIndex.build(app, listOf(song, song.copy(id = 99))))
            }
        }

        suspend fun awaitIndex(predicate: (LyricsSearchIndex) -> Boolean): LyricsSearchIndex = withTimeout(10_000) {
            var index = snapshots.receive()
            while (!predicate(index)) index = snapshots.receive()
            index
        }

        try {
            awaitIndex { it.isEmpty }
            db.lyrics().put(saved(missing, "Café night sky"))
            db.lyrics().put(saved(song, "[00:04.00]Downloaded tide\nCafé night sky, Café night sky"))
            val downloaded = awaitIndex { it.match("downloaded TIDE\t  CAFE\u0301") {}.isNotEmpty() }
            val match = downloaded.match("downloaded TIDE\t  CAFE\u0301") {}.single()
            assertEquals(song.stableKey, match.song.stableKey)
            assertEquals("Downloaded tide Café", match.excerpt.substring(match.highlightStart, match.highlightEnd))
            assertEquals(1, downloaded.match("café night sky") {}.size)
            assertTrue(downloaded.match("loaded tide café") {}.isEmpty())
            assertTrue(downloaded.match("downloaded tide caf") {}.isEmpty())
            assertTrue(downloaded.match("downloaded café sky") {}.isEmpty())
            assertTrue(downloaded.match("00 04 downloaded tide") {}.isEmpty())
            val punctuation = downloaded.match("downloaded, tide! café") {}.single()
            assertEquals("Downloaded tide Café",
                punctuation.excerpt.substring(punctuation.highlightStart, punctuation.highlightEnd))
            assertTrue(downloaded.match("00:04") {}.isEmpty())

            val imported = LyricsRepository.importText(app, song,
                "[00:03.000]夜の  COAST\n[00:01.200]Straße\n[00:02.000]\n")
            LyricsRepository.keepSyncDraft(app, song, LyricsSyncDraft(listOf("Unfinished draft words"), listOf(null), true))
            val synced = awaitIndex { it.match("STRASSE 夜の coast") {}.isNotEmpty() }
            val unicode = synced.match("STRASSE 夜の coast") {}.single()
            assertEquals("Straße 夜の COAST", unicode.excerpt.substring(unicode.highlightStart, unicode.highlightEnd))
            assertTrue(synced.match("00 03 strasse") {}.isEmpty())
            assertTrue(synced.match("unfinished draft words") {}.isEmpty())
            assertTrue(synced.match("downloaded tide café") {}.isEmpty())

            LyricsRepository.selectSource(app, song, "fetched")
            awaitIndex { it.match("downloaded tide café") {}.isNotEmpty() }
            val downloadedEntry = LyricsRepository.savedEntries(app).single { it.songUri == song.stableKey }
            LyricsRepository.deleteSavedLyrics(app, downloadedEntry)
            val fallback = awaitIndex { it.match("Straße 夜の coast") {}.isNotEmpty() }
            assertTrue(fallback.match("downloaded tide café") {}.isEmpty())

            LyricsRepository.saveEditedLyrics(app, song, imported, listOf("Étoile", "", "潮の音 horizon"))
            val edited = awaitIndex { it.match("e\u0301toile 潮の音 horizon") {}.isNotEmpty() }
            assertTrue(edited.match("strasse 夜の coast") {}.isEmpty())
            RexyBackupExporter.export(app, Uri.fromFile(backup))
            RexyBackupRestorer.inspect(app, Uri.fromFile(backup)).use { preview ->
                deleteLyrics(song)
                awaitIndex { it.isEmpty }
                RexyBackupRestorer.restore(app, preview)
                val restored = awaitIndex { it.match("étoile 潮の音 horizon") {}.isNotEmpty() }
                assertTrue(restored.match("unfinished draft words") {}.isEmpty())
            }
        } finally {
            observer.cancel()
            app.contentResolver.delete(media, null, null)
            deleteLyrics(song)
            deleteLyrics(missing)
            backup.delete()
        }
    }

    @Test fun lyricRowsFollowMetadataAndPlayInLightAndDarkWithoutKeepingOldQueryResults() {
        val ordinary = LocalSong(3, "Soft Yellow Rain", "Fixture artist", 1000, Uri.parse("content://test/tracks/3"))
        val lyric = ordinary.copy(id = 4, title = "Lyric fixture", uri = Uri.parse("content://test/tracks/4"))
        val songs = listOf(ordinary, lyric)
        val query = mutableStateOf("soft yellow rain")
        val dark = mutableStateOf(false)
        val active = mutableStateOf(true)
        val played = mutableStateOf<Pair<LocalSong, List<LocalSong>>?>(null)
        runBlocking(Dispatchers.IO) { db.lyrics().put(saved(lyric, "Soft Yellow Rain\nGreen Painted Horizon /developer")) }
        try {
            compose.setContent {
                RexyTheme(darkTheme = dark.value) {
                    SearchScreen(songs, true, false, false, {}, query.value, { query.value = it },
                        { song, queue -> played.value = song to queue }, active = active.value)
                }
            }
            waitForText("Soft Yellow Rain")
            compose.onNodeWithText("Search lyrics").assertIsNotSelected()
            compose.onNodeWithText("Lyrics matches").assertDoesNotExist()
            compose.onNodeWithText("Search lyrics").performClick().assertIsSelected()
            waitForText("Lyric fixture")
            assertTrue(compose.onNodeWithText("Soft Yellow Rain").fetchSemanticsNode().boundsInRoot.top <
                compose.onNodeWithText("Lyrics matches").fetchSemanticsNode().boundsInRoot.top)
            val excerpt = compose.onNodeWithText("Soft Yellow Rain Green Painted Horizon /developer", substring = true)
                .fetchSemanticsNode().config[SemanticsProperties.Text]
                .single { it.text.startsWith("Soft") }
            val highlight = excerpt.spanStyles.single()
            assertEquals("Soft Yellow Rain", excerpt.text.substring(highlight.start, highlight.end))

            compose.onNodeWithText("Search lyrics").performClick().assertIsNotSelected()
            compose.onNodeWithText("Lyrics matches").assertDoesNotExist()
            compose.onNodeWithText("Soft Yellow Rain").assertExists()
            compose.onNodeWithText("Search lyrics").performClick()
            waitForText("Lyric fixture")
            compose.runOnIdle {
                dark.value = true
                query.value = "yellow"
            }
            waitForText("Use at least 3 different words and 10 characters across them.")
            compose.onNodeWithText("Soft Yellow Rain").assertIsDisplayed()
            compose.onNodeWithText("Lyrics matches").assertDoesNotExist()
            compose.mainClock.autoAdvance = false
            try {
                repeat(4) {
                    for (next in listOf("soft yellow rain", "unmatched phrase here", "green painted horizon")) {
                        compose.runOnUiThread { query.value = next }
                        compose.mainClock.advanceTimeByFrame()
                    }
                }
            } finally {
                compose.mainClock.autoAdvance = true
            }
            waitForText("Lyrics matches")
            compose.onNodeWithText("Soft Yellow Rain").assertDoesNotExist()
            compose.onNodeWithText("Lyric fixture").assertHasClickAction().assertIsEnabled().performClick()
            compose.waitUntil(5_000) { played.value != null }
            compose.runOnIdle { assertEquals(lyric to listOf(lyric), played.value) }

            compose.runOnIdle { query.value = "unmatched phrase here" }
            waitForText("No results for “unmatched phrase here”")
            compose.onNodeWithText("Lyric fixture").assertDoesNotExist()
            pressBack()
            compose.onNodeWithText("Browse artists").assertExists()
            compose.onNodeWithText("Search lyrics").assertIsNotSelected()
            compose.onNodeWithText("Search lyrics").performClick().assertIsSelected()
            compose.runOnIdle { active.value = false }
            compose.runOnIdle { active.value = true }
            compose.onNodeWithText("Search lyrics").assertIsNotSelected()

            compose.onNode(hasSetTextAction()).performTextInput("/developer")
            compose.onNode(hasSetTextAction()).performImeAction()
            waitForText("FROM THE DEVELOPER")
            compose.onNodeWithText("Lyrics matches").assertDoesNotExist()
        } finally {
            runBlocking(Dispatchers.IO) { deleteLyrics(lyric) }
        }
    }

    @Test fun switchingLibrariesDuringTypingPublishesOnlyTheLatestSongsAndLyrics() {
        val old = LocalSong(101, "Earlier recording", "Test", 1000, Uri.parse("content://test/101"))
        val new = old.copy(id = 102, title = "Updated recording", uri = Uri.parse("content://test/102"))
        val songs = mutableStateOf(listOf(old))
        val query = mutableStateOf("silver clouds above")
        val played = mutableStateOf<List<LocalSong>?>(null)
        runBlocking(Dispatchers.IO) {
            listOf(old, new).forEach { db.lyrics().put(saved(it, "Silver clouds above")) }
        }
        try {
            compose.setContent {
                RexyTheme {
                    SearchScreen(songs.value, true, false, false, {}, query.value, { query.value = it },
                        { _, queue -> played.value = queue })
                }
            }
            compose.onNodeWithText("Search lyrics").performClick()
            waitForText(old.title)
            compose.mainClock.autoAdvance = false
            try {
                for (text in listOf("earlier", "silver clouds above", "updated", "silver clouds above")) {
                    compose.runOnUiThread {
                        query.value = text
                        songs.value = listOf(if (text == "earlier") old else new)
                    }
                    compose.mainClock.advanceTimeByFrame()
                }
            } finally {
                compose.mainClock.autoAdvance = true
            }
            waitForText(new.title)
            compose.onNodeWithText(old.title).assertDoesNotExist()
            compose.onNodeWithText(new.title).performClick()
            compose.waitUntil(5_000) { played.value != null }
            assertEquals(listOf(new), played.value)
        } finally {
            runBlocking(Dispatchers.IO) { deleteLyrics(old); deleteLyrics(new) }
        }
    }

    @Test fun lyricMatchesInitiallyShowFiveThenExpandAndResetOnQueryChange() {
        val songs = List(6) { i ->
            LocalSong(100L + i, "Result ${i + 1}", "Fixture artist", 1000,
                Uri.parse("content://test/lyric-limit/$i"), persistentKey = "lyric-limit-$i")
        }
        val query = mutableStateOf("silver clouds above")
        runBlocking(Dispatchers.IO) {
            songs.forEach { db.lyrics().put(saved(it, "Silver clouds above\nDon't stop drifting")) }
        }
        try {
            compose.setContent {
                RexyTheme(darkTheme = true) {
                    SearchScreen(songs, true, false, false, {}, query.value, { query.value = it }, { _, _ -> })
                }
            }
            compose.onNodeWithText("Search lyrics").performClick()
            waitForText("Lyrics matches")
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Show all (6)"))
            compose.onNodeWithText("Show all (6)").assertIsDisplayed().performClick()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Result 6"))
            compose.onNodeWithText("Result 6").assertIsDisplayed()
            compose.runOnIdle { query.value = "dont stop drifting" }
            waitForText("Lyrics matches")
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Result 1"))
            val excerpt = compose.onNodeWithText("Result 1")
                .fetchSemanticsNode().config[SemanticsProperties.Text]
                .single { it.text.endsWith("Don't stop drifting") }
            val highlight = excerpt.spanStyles.single()
            assertEquals("Don't stop drifting", excerpt.text.substring(highlight.start, highlight.end))
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Show all (6)"))
            compose.onNodeWithText("Show all (6)").assertIsDisplayed()
        } finally {
            runBlocking(Dispatchers.IO) { songs.forEach { deleteLyrics(it) } }
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun saved(song: LocalSong, text: String) =
        LyricsEntry(song.stableKey, "fetched", song.title, song.artist, song.album, song.durationMs,
            JSONObject().put("plainLyrics", text).toString(), false, null)

    private fun deleteLyrics(song: LocalSong) {
        db.runInTransaction(Runnable {
            db.openHelper.writableDatabase.execSQL(
                "DELETE FROM lyrics_entries WHERE songKey = ?", arrayOf(song.stableKey)
            )
            db.openHelper.writableDatabase.execSQL(
                "DELETE FROM lyrics_source_choices WHERE songKey = ?", arrayOf(song.stableKey)
            )
        })
    }
}
