package com.rex.rexy.playback

import com.rex.rexy.data.local.ListeningCheckpoint
import com.rex.rexy.data.local.ListeningSong
import com.rex.rexy.data.local.PendingListeningWrites
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PendingListeningWritesTest {
    @Test
    fun failureRetainsFinalWritesAndCoalescesSubsequentCheckpoints() {
        val first = ListeningCheckpoint("first", ListeningSong("key", "Song", "Artist", "Album", 60_000), 1, 10_000)
        val second = first.copy(sessionId = "second", startedAtMs = 2)
        val pending = PendingListeningWrites()
        val delivered = mutableListOf<ListeningCheckpoint>()
        pending.add(first)
        pending.add(first.copy(completed = true))
        pending.add(first.copy(listenedMs = 15_000))
        pending.add(second)
        assertThrows(IllegalStateException::class.java) {
            pending.drain {
                if (it.sessionId == "second") error("Temporary write failure")
                delivered += it
            }
        }
        pending.add(second.copy(listenedMs = 12_000))
        pending.drain { delivered += it }
        pending.drain { error("Already delivered") }

        assertEquals(listOf(first.copy(completed = true), second.copy(listenedMs = 12_000)), delivered)
    }
}
