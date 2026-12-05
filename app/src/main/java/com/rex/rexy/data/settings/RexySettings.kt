package com.rex.rexy.data.settings

import android.content.Context

object RexySettings {

    private const val PREFS = "rexy_settings"

    private const val AUTO_FETCH_LYRICS =
        "auto_fetch_lyrics"

    private const val KEEP_LYRICS_SCREEN_AWAKE =
        "keep_lyrics_screen_awake"

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

    fun autoFetchLyrics(context: Context): Boolean {
        return preferences(context)
            .getBoolean(AUTO_FETCH_LYRICS, true)
    }

    fun setAutoFetchLyrics(
        context: Context,
        enabled: Boolean
    ) {
        preferences(context)
            .edit()
            .putBoolean(AUTO_FETCH_LYRICS, enabled)
            .apply()
    }

    fun keepLyricsScreenAwake(context: Context): Boolean {
        return preferences(context)
            .getBoolean(KEEP_LYRICS_SCREEN_AWAKE, true)
    }

    fun setKeepLyricsScreenAwake(
        context: Context,
        enabled: Boolean
    ) {
        preferences(context)
            .edit()
            .putBoolean(KEEP_LYRICS_SCREEN_AWAKE, enabled)
            .apply()
    }
}