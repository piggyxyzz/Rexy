package com.rex.rexy.data.metadata

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.core.app.ActivityScenario
import com.rex.rexy.MainActivity
import androidx.test.platform.app.InstrumentationRegistry
import com.rex.rexy.data.artist.ArtistProfileRepository
import com.rex.rexy.data.artist.ArtistProfileRequest
import com.rex.rexy.data.local.LocalSongReader
import com.rex.rexy.data.local.RexyDatabase
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.settings.RexySettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LiveLibraryProbe {
    @Test
    fun report() = runBlocking(Dispatchers.IO) {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("rexyLiveReport") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val songs = LocalSongReader.read(context)
        val dao = RexyDatabase.create(context).musicMetadata()
        if (args.getString("rexyLiveAwait") == "true") {
            val eligible = songs.filter { MetadataQuery.from(it) != null }.map { it.stableKey }.toSet()
            ActivityScenario.launch(MainActivity::class.java).use {
                withTimeoutOrNull(480_000) {
                    var lastCount = -1
                    while (true) {
                        val completed = dao.statuses().count { it.songKey in eligible }
                        if (lastCount != completed) {
                            Log.i(TAG, "PROGRESS $completed/${eligible.size}")
                            lastCount = completed
                        }
                        if (completed == eligible.size) break
                        delay(3_000)
                    }
                }
            }
        }
        val statuses = dao.statuses().associateBy { it.songKey }
        val enriched = dao.observeMatches().first().associate { it.songKey to it.metadata() }
        Log.i(TAG, "CONFIG configured=${MusicBrainzHttp.configured} enabled=${RexySettings.autoEnrichMusicLibrary(context)} songs=${songs.size}")
        for (song in songs) {
            val metadata = enriched[song.stableKey]
            val status = statuses[song.stableKey]
            Log.i(TAG, listOf(song.title, song.artist, song.durationMs, song.album,
                metadata?.recordingId, metadata?.album, metadata?.releaseYear,
                metadata?.artistIds?.joinToString(","), status?.retryAtMs,
                MetadataQuery.from(song) != null).joinToString("|") { it?.toString().orEmpty() })
        }
        if (args.getString("rexyLivePortraits") != "true") return@runBlocking
        val repo = ArtistProfileRepository.get(context)
        for ((artist, group) in songs.map { song -> song.copy(enrichedMetadata = enriched[song.stableKey]) }
            .groupBy { it.displayArtist }) {
            val request = ArtistProfileRequest.fromSongs(artist, group)
            val verifiedId = request.musicBrainzArtistId ?: continue
            val previous = repo.load(request, allowNetwork = false)
            val legacy = repo.load(request.copy(musicBrainzArtistId = null), allowNetwork = false)
            val current = previous ?: repo.load(request)
            Log.i(TAG, "PORTRAIT|$artist|$verifiedId|${previous?.profile?.wikidataId.orEmpty()}|${legacy?.profile?.wikidataId.orEmpty()}|${current?.profile?.wikidataId.orEmpty()}|${current?.profile?.portrait?.sourceUrl.orEmpty()}")
        }
    }

    private companion object {
        const val TAG = "RexyLiveLibrary"
    }
}
