package com.rex.rexy.feature.home

import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar

/** One private, date-based greeting. No background work or visible progress. */
internal object MidnightOwlManager {
    private const val PREFS = "rexy_midnight_owl"
    private const val LAST_DATE = "last_date"
    private const val LAST_DIALOGUE = "last_dialogue"
    private const val ABSENCE_DAYS = 14

    private val dialogues = listOf(
        "Everyone's asleep. Except you and the bugs in my source code.",
        "Oh. It's you again.",
        "I'm starting to think your clock is broken.",
        "My developer forgot to implement a bedtime.",
        "Well, hello again, nocturnal creature."
    )

    private fun dateKey(date: Calendar): Int =
        date.get(Calendar.YEAR) * 1000 + date.get(Calendar.DAY_OF_YEAR)

    internal fun nextDialogue(lastDate: Int, lastDialogue: Int, now: Calendar): Int {
        val today = dateKey(now)
        if (lastDate == 0 || lastDialogue !in dialogues.indices) return 0
        // Reopening Home on the same date (or moving the clock back) is not a new visit.
        if (today <= lastDate) return lastDialogue

        val cutoff = (now.clone() as Calendar).apply {
            add(Calendar.DAY_OF_YEAR, -ABSENCE_DAYS)
        }
        if (lastDate <= dateKey(cutoff)) return 4

        return when (lastDialogue) {
            0 -> 1
            1 -> 2
            2 -> 3
            else -> 2
        }
    }

    @Synchronized
    fun greeting(context: Context, now: Calendar): String? {
        if (now.get(Calendar.HOUR_OF_DAY) !in 0..2) return null

        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastDate = prefs.getInt(LAST_DATE, 0)
        val lastDialogue = prefs.getInt(LAST_DIALOGUE, -1)
        val today = dateKey(now)
        val index = nextDialogue(lastDate, lastDialogue, now)

        if (today > lastDate || lastDialogue !in dialogues.indices) {
            prefs.edit()
                .putInt(LAST_DATE, today)
                .putInt(LAST_DIALOGUE, index)
                .apply()
        }
        return dialogues[index]
    }
}

@Composable
internal fun rememberMidnightOwlGreeting(): String? {
    val context = LocalContext.current
    val greeting by produceState<String?>(initialValue = null, key1 = context) {
        val lifecycle = midnightOwlLifecycleOwner(context)?.lifecycle ?: return@produceState
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val now = Calendar.getInstance()
            value = withContext(Dispatchers.IO) {
                MidnightOwlManager.greeting(context, now)
            }

            // Remove the greeting at 3 AM if Home stays open. Do not record a
            // midnight visit merely because an unattended app crosses midnight.
            if (value != null) {
                val end = (now.clone() as Calendar).apply {
                    set(Calendar.HOUR_OF_DAY, 3)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                delay((end.timeInMillis - System.currentTimeMillis()).coerceAtLeast(0L))
                value = null
            }
            awaitCancellation()
        }
    }
    return greeting
}

private tailrec fun midnightOwlLifecycleOwner(context: Context): LifecycleOwner? = when {
    context is LifecycleOwner -> context
    context is ContextWrapper && context.baseContext !== context ->
        midnightOwlLifecycleOwner(context.baseContext)
    else -> null
}
