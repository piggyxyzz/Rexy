package com.rex.rexy.data.settings

import android.content.Context

internal object RecentSearches {
    const val MAX_ENTRIES = 8
    private const val MAX_CHARS = 4096
    private const val KEY = "recent"

    fun isValid(term: String) = term.length <= MAX_CHARS && term.isNotBlank() && '\n' !in term

    private fun preferences(context: Context) =
        context.getSharedPreferences("rexy_search", Context.MODE_PRIVATE)

    fun read(context: Context): List<String> =
        preferences(context).getString(KEY, "").orEmpty().split('\n').filter(::isValid)

    fun edit(context: Context, terms: List<String>) =
        preferences(context).edit().putString(KEY, terms.joinToString("\n"))
}
