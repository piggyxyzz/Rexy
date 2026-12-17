package com.rex.rexy.ui.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal class MusicLibraryReadStatus {
    private data class CompletedRead(val revision: Pair<Int, Int>, val succeeded: Boolean)

    private var completed by mutableStateOf<CompletedRead?>(null)

    fun isVerified(revision: Pair<Int, Int>): Boolean =
        completed == CompletedRead(revision, succeeded = true)

    fun hasFailed(revision: Pair<Int, Int>): Boolean =
        completed == CompletedRead(revision, succeeded = false)

    fun complete(revision: Pair<Int, Int>, succeeded: Boolean) {
        completed = CompletedRead(revision, succeeded)
    }

    fun reset() {
        completed = null
    }
}

private val musicReadDelaysMs = longArrayOf(0L, 250L, 750L)

internal suspend fun <T> readMusicLibraryWithRetry(
    isCurrent: () -> Boolean,
    onFailure: () -> Unit,
    read: suspend () -> T
): Result<T>? {
    var lastFailure: Exception? = null
    for (waitMs in musicReadDelaysMs) {
        delay(waitMs)
        if (!isCurrent()) return null
        try {
            val library = read()
            return if (isCurrent()) Result.success(library) else null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastFailure = e
            onFailure()
            if (!isCurrent()) return null
        }
    }
    return Result.failure(checkNotNull(lastFailure))
}
