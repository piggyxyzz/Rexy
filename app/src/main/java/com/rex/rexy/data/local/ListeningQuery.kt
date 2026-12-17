package com.rex.rexy.data.local

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen

internal enum class ListeningEvidence { NO_HISTORY, INSUFFICIENT, READY }

internal sealed interface ListeningQuery<out T : Any> {
    val data: T?

    data object Loading : ListeningQuery<Nothing> {
        override val data: Nothing? = null
    }

    data class Available<T : Any>(override val data: T) : ListeningQuery<T>
    data class Unavailable<T : Any>(override val data: T? = null) : ListeningQuery<T>
}

internal fun <T : Any, R : Any> ListeningQuery<T>.mapData(transform: (T) -> R): ListeningQuery<R> =
    when (this) {
        ListeningQuery.Loading -> ListeningQuery.Loading
        is ListeningQuery.Available -> ListeningQuery.Available(transform(data))
        is ListeningQuery.Unavailable -> ListeningQuery.Unavailable(data?.let(transform))
    }

internal fun <T : Any> ListeningQuery<T>.retain(previous: ListeningQuery<T>?): ListeningQuery<T> =
    when (this) {
        ListeningQuery.Loading -> previous ?: this
        is ListeningQuery.Available -> this
        is ListeningQuery.Unavailable -> if (data == null) ListeningQuery.Unavailable(previous?.data) else this
    }

internal fun <T : Any> observeListeningQuery(
    onFailure: (Exception) -> Unit,
    sleep: suspend (Long) -> Unit = { delay(it) },
    query: () -> Flow<T>
): Flow<ListeningQuery<T>> = flow {
    var previous: T? = null
    var failures = 0
    emitAll(flow { emitAll(query()) }
        .map<T, ListeningQuery<T>> {
            previous = it
            failures = 0
            ListeningQuery.Available(it)
        }
        .retryWhen { error, _ ->
            if (error !is Exception || error is CancellationException) return@retryWhen false
            if (failures == 0) onFailure(error)
            // Give a transient read one quiet retry, then keep the last result while retrying at a low rate.
            if (failures > 0) emit(ListeningQuery.Unavailable(previous))
            val delayMs = when (failures) {
                0 -> 1_000L
                1 -> 4_000L
                else -> 60_000L
            }
            failures = (failures + 1).coerceAtMost(2)
            sleep(delayMs)
            true
        }
        .onStart { emit(ListeningQuery.Loading) }
        .distinctUntilChanged())
}
