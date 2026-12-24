package com.example.ui.icons

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.example.R

/**
 * Variantes del icono de inicio (launcher) de MuZicBit.
 * El icono oscuro es el predeterminado.
 */
enum class AppLauncherIconVariant(
    val key: String,
    val label: String,
    val previewResId: Int
) {
    DARK("dark", "Oscuro", R.drawable.ic_launcher_dark_img),
    LIGHT("light", "Blanco", R.drawable.ic_launcher_light_img);

    companion object {
        fun fromKey(key: String?): AppLauncherIconVariant =
            entries.find { it.key.equals(key?.trim(), ignoreCase = true) } ?: DARK
    }
}

/**
 * Gestiona el cambio en caliente del icono de la aplicación mediante activity-alias
 * en AndroidManifest.xml sin cerrar el proceso ni tocar el motor de audio.
 */
object AppLauncherIconManager {
    private const val ALIAS_DARK = "com.example.MainActivityAliasDark"
    private const val ALIAS_LIGHT = "com.example.MainActivityAliasLight"

    fun currentVariant(context: Context): AppLauncherIconVariant {
        val pm = context.packageManager
        val lightState = pm.getComponentEnabledSetting(
            ComponentName(context.packageName, ALIAS_LIGHT)
        )
        return if (lightState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            AppLauncherIconVariant.LIGHT
        } else {
            AppLauncherIconVariant.DARK
        }
    }

    fun applyVariant(context: Context, variant: AppLauncherIconVariant): Boolean {
        val pm = context.packageManager
        val pkg = context.packageName
        val darkComponent = ComponentName(pkg, ALIAS_DARK)
        val lightComponent = ComponentName(pkg, ALIAS_LIGHT)

        val (enableComponent, disableComponent) = when (variant) {
            AppLauncherIconVariant.DARK -> darkComponent to lightComponent
            AppLauncherIconVariant.LIGHT -> lightComponent to darkComponent
        }

        return runCatching {
            val enableState = pm.getComponentEnabledSetting(enableComponent)
            val disableState = pm.getComponentEnabledSetting(disableComponent)

            val needsEnable = enableState != PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            val needsDisable = disableState != PackageManager.COMPONENT_ENABLED_STATE_DISABLED

            if (needsEnable) {
                pm.setComponentEnabledSetting(
                    enableComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            if (needsDisable) {
                pm.setComponentEnabledSetting(
                    disableComponent,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            true
        }.getOrDefault(false)
    }
}
