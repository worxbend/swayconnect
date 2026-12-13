package com.swayconnect.android.data

import android.content.Context
import androidx.core.content.edit
import com.swayconnect.android.ui.theme.HapticLevel
import com.swayconnect.android.ui.theme.ThemeMode

/** User preferences stored locally on the phone (docs/UX.md 10.1, 17.1). */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.System,
    val hapticLevel: HapticLevel = HapticLevel.Full,
    val reduceMotion: Boolean = false,
)

/** Local persistence for [AppSettings]. */
interface AppSettingsStore {
    fun load(): AppSettings
    fun save(settings: AppSettings)
}

/** Pure JVM store for unit tests and defaults. */
class InMemorySettingsStore(private var current: AppSettings = AppSettings()) : AppSettingsStore {
    override fun load(): AppSettings = current
    override fun save(settings: AppSettings) {
        current = settings
    }
}

/** SharedPreferences-backed store for Android. Unknown enum names fall back safely to defaults. */
class SharedPrefsSettingsStore(context: Context) : AppSettingsStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)

    override fun load(): AppSettings = AppSettings(
        themeMode = parseThemeMode(prefs.getString(KEY_THEME, null)),
        hapticLevel = parseHapticLevel(prefs.getString(KEY_HAPTICS, null)),
        reduceMotion = prefs.getBoolean(KEY_REDUCE_MOTION, false),
    )

    override fun save(settings: AppSettings) {
        prefs.edit {
            putString(KEY_THEME, settings.themeMode.name)
            putString(KEY_HAPTICS, settings.hapticLevel.name)
            putBoolean(KEY_REDUCE_MOTION, settings.reduceMotion)
        }
    }

    internal companion object {
        private const val PREFS_FILE = "swayconnect_settings"
        private const val KEY_THEME = "theme_mode"
        private const val KEY_HAPTICS = "haptic_level"
        private const val KEY_REDUCE_MOTION = "reduce_motion"

        fun parseThemeMode(raw: String?): ThemeMode =
            ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.System

        fun parseHapticLevel(raw: String?): HapticLevel =
            HapticLevel.entries.firstOrNull { it.name == raw } ?: HapticLevel.Full
    }
}
