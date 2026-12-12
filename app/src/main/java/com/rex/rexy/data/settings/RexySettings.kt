package com.rex.rexy.data.settings

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

enum class Appearance(val preferenceValue: String) {
    System("system"),
    Light("light"),
    Dark("dark");

    fun resolveDark(systemDark: Boolean): Boolean = when (this) {
        System -> systemDark
        Light -> false
        Dark -> true
    }
}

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

    private const val APPEARANCE = "appearance"

    private fun SharedPreferences.readAppearance(): Appearance {
        val value = getString(APPEARANCE, null)
        return Appearance.entries.firstOrNull { it.preferenceValue == value } ?: Appearance.System
    }

    fun appearance(context: Context): Appearance = preferences(context).readAppearance()

    fun observeAppearance(context: Context) = callbackFlow {
        val prefs = preferences(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == APPEARANCE || key == null) trySend(prefs.readAppearance())
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(prefs.readAppearance())
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun setAppearance(context: Context, appearance: Appearance) {
        preferences(context).edit().putString(APPEARANCE, appearance.preferenceValue).apply()
    }

    private const val DOWNLOAD_ARTIST_PROFILES = "download_artist_profiles"

    fun downloadArtistProfiles(context: Context): Boolean =
        preferences(context).getBoolean(DOWNLOAD_ARTIST_PROFILES, true)

    fun observeDownloadArtistProfiles(context: Context) = callbackFlow {
        val prefs = preferences(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == DOWNLOAD_ARTIST_PROFILES || key == null) {
                trySend(prefs.getBoolean(DOWNLOAD_ARTIST_PROFILES, true))
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(prefs.getBoolean(DOWNLOAD_ARTIST_PROFILES, true))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun setDownloadArtistProfiles(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(DOWNLOAD_ARTIST_PROFILES, enabled).apply()
    }

    private const val AUTO_ENRICH_MUSIC_LIBRARY = "auto_enrich_music_library"

    fun autoEnrichMusicLibrary(context: Context): Boolean =
        preferences(context).getBoolean(AUTO_ENRICH_MUSIC_LIBRARY, true)

    fun observeAutoEnrichMusicLibrary(context: Context) = callbackFlow {
        val prefs = preferences(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == AUTO_ENRICH_MUSIC_LIBRARY || key == null) {
                trySend(prefs.getBoolean(AUTO_ENRICH_MUSIC_LIBRARY, true))
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(prefs.getBoolean(AUTO_ENRICH_MUSIC_LIBRARY, true))
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun setAutoEnrichMusicLibrary(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(AUTO_ENRICH_MUSIC_LIBRARY, enabled).apply()
    }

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
