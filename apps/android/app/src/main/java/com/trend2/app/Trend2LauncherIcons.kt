package com.trend2.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

internal data class Trend2LauncherIconOption(
    val id: String,
    val label: String,
    val description: String,
    val aliasSuffix: String,
    val previewResource: Int,
    val enabledByDefault: Boolean = false
)

/** Switches the single visible launcher entry through manifest activity aliases. */
internal object Trend2LauncherIcons {
    private const val PREFS = "trend2_launcher_icon"
    private const val SELECTED_KEY = "selected_icon"
    const val CLASSIC_ID = "classic"

    val options = listOf(
        Trend2LauncherIconOption(
            id = CLASSIC_ID,
            label = "السلة والخصم",
            description = "الأيقونة الحالية",
            aliasSuffix = ".LauncherClassic",
            previewResource = R.drawable.trend2_next_icon_foreground
        ),
        Trend2LauncherIconOption(
            id = "binoculars",
            label = "المنظار",
            description = "أيقونة مراقبة العروض والبحث",
            aliasSuffix = ".LauncherBinoculars",
            previewResource = R.drawable.ic_launcher_binoculars,
            enabledByDefault = true
        ),
        Trend2LauncherIconOption(
            id = "safe",
            label = "الخزنة والخصم",
            description = "أيقونة اكتشاف الخصومات المحفوظة",
            aliasSuffix = ".LauncherSafe",
            previewResource = R.drawable.ic_launcher_safe
        )
    )

    fun ensureDefault(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(SELECTED_KEY)) apply(context, "binoculars")
    }

    fun selectedId(context: Context): String {
        val manager = context.packageManager
        return options.firstOrNull { option ->
            val state = manager.getComponentEnabledSetting(component(context, option))
            when (state) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> false
                else -> option.enabledByDefault
            }
        }?.id ?: CLASSIC_ID
    }

    fun apply(context: Context, id: String): Boolean {
        val selected = options.firstOrNull { it.id == id } ?: return false
        val manager = context.packageManager
        val previous = selectedId(context)
        return try {
            // Enable the requested launcher entry before disabling the old one, avoiding
            // a moment when the launcher has no enabled MAIN/LAUNCHER activity.
            manager.setComponentEnabledSetting(
                component(context, selected),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            options.filterNot { it.id == selected.id }.forEach { option ->
                manager.setComponentEnabledSetting(
                    component(context, option),
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP
                )
            }
            check(
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(SELECTED_KEY, selected.id)
                    .commit()
            ) { "LAUNCHER_ICON_PREFERENCE_SAVE_FAILED" }
            true
        } catch (_: RuntimeException) {
            // Restore the previous known icon if the launcher rejects a component change.
            options.firstOrNull { it.id == previous }?.let { old ->
                runCatching {
                    manager.setComponentEnabledSetting(
                        component(context, old),
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                    )
                    options.filterNot { it.id == old.id }.forEach { option ->
                        manager.setComponentEnabledSetting(
                            component(context, option),
                            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                            PackageManager.DONT_KILL_APP
                        )
                    }
                }
            }
            false
        }
    }

    private fun component(context: Context, option: Trend2LauncherIconOption): ComponentName =
        ComponentName(context.packageName, context.packageName + option.aliasSuffix)
}
