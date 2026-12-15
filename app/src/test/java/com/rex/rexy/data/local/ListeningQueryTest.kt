package com.rex.rexy.data.local

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ListeningQueryTest {
    @Test
    fun transientFailureKeepsPublishedDataAndRecoveryDoesNotEmitAnotherLoadingState() = runBlocking {
        val waits = mutableListOf<Long>()
        var attempt = 0
        val states = observeListeningQuery(onFailure = {}, sleep = { waits += it }) {
            flow {
                when (++attempt) {
                    1 -> {
                        emit(listOf(1))
                        error("Read failed after producing a result")
                    }
                    2 -> error("Read still unavailable")
                    else -> emit(listOf(2))
                }
            }
        }.toList()

        assertEquals(listOf(1_000L, 4_000L), waits)
        assertEquals(
            listOf(ListeningQuery.Loading, ListeningQuery.Available(listOf(1)),
                ListeningQuery.Unavailable(listOf(1)), ListeningQuery.Available(listOf(2))),
            states
        )
    }

    @Test
    fun failureWithoutHistoryIsDistinctFromSuccessfulEmptyRead() = runBlocking {
        var attempt = 0
        val states = observeListeningQuery(onFailure = {}, sleep = {}) {
            if (++attempt < 3) error("Could not open database")
            flow { emit(emptyList<Int>()) }
        }.toList()
        assertEquals(
            listOf(ListeningQuery.Loading, ListeningQuery.Unavailable<List<Int>>(), ListeningQuery.Available(emptyList())),
            states
        )
    }

    @Test
    fun sustainedFailureBacksOffAndCancellationStopsRetries() {
        val waits = mutableListOf<Long>()
        assertThrows(CancellationException::class.java) {
            runBlocking {
                observeListeningQuery<Unit>(
                    onFailure = {},
                    sleep = {
                        waits += it
                        if (waits.size == 4) throw CancellationException("Tab left")
                    }
                ) { error("Still unavailable") }.toList()
            }
        }
        assertEquals(listOf(1_000L, 4_000L, 60_000L, 60_000L), waits)
    }
}
