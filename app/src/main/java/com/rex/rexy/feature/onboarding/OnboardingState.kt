package com.rex.rexy.feature.onboarding

import android.content.Context
import android.content.pm.PackageManager

internal enum class OnboardingStage {
    Welcome,
    MusicAccess, // Resumes installs saved on the former separate permission screen.
    Preparing,
    Complete;

    val canRequestMusic: Boolean
        get() = this == Welcome || this == MusicAccess
}

internal object OnboardingState {
    private const val PREFS = "rexy_onboarding"
    private const val STAGE = "stage"
    private const val COMPLETE = "complete"
    private const val REQUESTED_MUSIC = "requested_music"

    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Suppress("DEPRECATION")
    fun load(context: Context): OnboardingStage {
        val preferences = preferences(context)
        if (preferences.getBoolean(COMPLETE, false)) return OnboardingStage.Complete

        val savedName = preferences.getString(STAGE, null)
        val savedStage = OnboardingStage.entries.firstOrNull { it.name == savedName }
        val sameInstall = if (savedStage == null) {
            try {
                val info = context.packageManager.getPackageInfo(context.packageName, 0)
                info.firstInstallTime > 0L && info.firstInstallTime == info.lastUpdateTime
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        } else {
            false
        }

        val restoredLegacyData = sameInstall && listOf("rexy_playback_state", "rexy_settings").any {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).all.isNotEmpty()
        }
        return initialOnboardingStage(savedStage, sameInstall && !restoredLegacyData)
            .also { save(context, it) }
    }

    fun save(context: Context, stage: OnboardingStage) {
        preferences(context).edit()
            .putString(STAGE, stage.name)
            .putBoolean(COMPLETE, stage == OnboardingStage.Complete)
            .apply()
    }

    fun hasRequestedMusic(context: Context): Boolean =
        preferences(context).getBoolean(REQUESTED_MUSIC, false)

    fun markMusicRequested(context: Context) {
        preferences(context).edit().putBoolean(REQUESTED_MUSIC, true).apply()
    }
}

internal fun initialOnboardingStage(saved: OnboardingStage?, freshInstall: Boolean): OnboardingStage =
    saved ?: if (freshInstall) OnboardingStage.Welcome else OnboardingStage.Complete

internal fun preparationFinished(
    permissionGranted: Boolean,
    loading: Boolean,
    readFailed: Boolean
): Boolean = !permissionGranted || (!loading && !readFailed)
