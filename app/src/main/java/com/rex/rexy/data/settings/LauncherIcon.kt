package com.rex.rexy.data.settings

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.annotation.DrawableRes
import com.rex.rexy.R

internal enum class LauncherIcon(
    @get:DrawableRes val icon: Int,
    private val alias: String
) {
    Dark(R.mipmap.ic_rexy_dark, "LauncherIconDark"),
    Light(R.mipmap.ic_rexy_light, "LauncherIconLight");

    internal fun component(context: Context): ComponentName =
        ComponentName(context.packageName, "${context.packageName}.$alias")
}

internal object LauncherIcons {
    // Android persists component overrides across restarts and package updates.
    @Synchronized
    fun current(context: Context): LauncherIcon = enabledIcons(context).singleOrNull()
        ?: LauncherIcon.Dark

    @Synchronized
    fun reconcile(context: Context) {
        if (enabledIcons(context).size != 1) select(context, LauncherIcon.Dark)
    }

    @Synchronized
    fun select(context: Context, icon: LauncherIcon): Boolean {
        if (enabledIcons(context) == listOf(icon)) return true

        val manager = context.packageManager
        val selected = icon.component(context)
        val other = LauncherIcon.entries.single { it != icon }.component(context)
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val flags = PackageManager.DONT_KILL_APP or PackageManager.SYNCHRONOUS
                manager.setComponentEnabledSettings(
                    listOf(
                        PackageManager.ComponentEnabledSetting(
                            selected, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags
                        ),
                        PackageManager.ComponentEnabledSetting(
                            other, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags
                        )
                    )
                )
            } else {
                val original = manager.getComponentEnabledSetting(selected)
                val flags = PackageManager.DONT_KILL_APP
                // Older Android versions need an enabled entry throughout the switch.
                manager.setComponentEnabledSetting(selected, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, flags)
                try {
                    manager.setComponentEnabledSetting(other, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, flags)
                } catch (error: RuntimeException) {
                    manager.setComponentEnabledSetting(selected, original, flags)
                    throw error
                }
            }
            true
        } catch (error: RuntimeException) {
            Log.w("LauncherIcons", "Could not switch launcher icon", error)
            false
        }
    }

    private fun enabledIcons(context: Context): List<LauncherIcon> =
        LauncherIcon.entries.filter { icon ->
            when (context.packageManager.getComponentEnabledSetting(icon.component(context))) {
                PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> icon == LauncherIcon.Dark
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                else -> false
            }
        }
}
