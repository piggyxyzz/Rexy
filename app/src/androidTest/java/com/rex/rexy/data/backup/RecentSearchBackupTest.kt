package com.rex.rexy.data.backup

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecentSearchBackupTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = app.getSharedPreferences("rexy_search", Context.MODE_PRIVATE)
    private val atLimit = "a".repeat(4096)
    private val oversized = "b".repeat(4097)

    private fun withBackup(test: suspend (File) -> Unit) = runBlocking<Unit>(Dispatchers.IO) {
        check(app.packageName == "com.rex.rexy.instrumented")
        val previous = prefs.getString("recent", null)
        val file = File.createTempFile("recent-search-", ".rexybackup", app.cacheDir)
        try {
            test(file)
        } finally {
            prefs.edit().putString("recent", previous).commit()
            file.delete()
        }
    }

    @Test fun exportSkipsOnlyOversizedLocalSearchesWithoutEditingPreferences() = withBackup { file ->
        val history = "First\n$oversized\nx\n$atLimit\nFour\nFive\nSix\nSeven\nLast"
        check(prefs.edit().putString("recent", history).commit())
        val uri = Uri.fromFile(file)
        RexyBackupExporter.export(app, uri)
        RexyBackupRestorer.inspect(app, uri).use {
            assertEquals(listOf("First", "x", atLimit, "Four", "Five", "Six", "Seven", "Last"), it.data.searches)
        }
        assertEquals(history, prefs.getString("recent", null))
    }

    @Test fun validRestoreWithOversizedLocalSearchCreatesUsableSafetyBackup() = withBackup { file ->
        val uri = Uri.fromFile(file)
        check(prefs.edit().putString("recent", "local\n$atLimit\nImported").commit())
        RexyBackupExporter.export(app, uri)
        check(prefs.edit().putString("recent", "Local\n$oversized\nKept").commit())
        RexyBackupRestorer.inspect(app, uri).use { RexyBackupRestorer.restore(app, it) }
        assertEquals("Local\nKept\n$atLimit\nImported", prefs.getString("recent", null))

        val safety = File(app.filesDir, "restore-safety").listFiles().orEmpty().single {
            it.name.startsWith("before-restore-") && it.extension == "rexybackup"
        }
        RexyBackupRestorer.inspect(app, Uri.fromFile(safety)).use {
            assertEquals(listOf("Local", "Kept"), it.data.searches)
        }
    }

    @Test fun incomingSearchesAccept4096CharactersButRejectOversizedOrMalformedEntries() = withBackup { file ->
        val uri = Uri.fromFile(file)
        check(prefs.edit().putString("recent", atLimit).commit())
        RexyBackupExporter.export(app, uri)
        RexyBackupRestorer.inspect(app, uri).use { assertEquals(listOf(atLimit), it.data.searches) }

        val backup = JSONObject(file.readText())
        suspend fun assertRejected(entries: JSONArray, reason: String) {
            backup.getJSONObject("settings").put("recentSearches", entries)
            file.writeText(backup.toString())
            val error = runCatching { RexyBackupRestorer.inspect(app, uri).use {} }.exceptionOrNull()
            assertEquals(reason, error?.message)
        }
        for (invalid in listOf(oversized, "   ", "two\nlines", 42)) {
            assertRejected(JSONArray().put("Valid").put(invalid), "Invalid search history.")
        }
        assertRejected(JSONArray(List(9) { "Query $it" }), "Too many recent searches.")
    }
}
