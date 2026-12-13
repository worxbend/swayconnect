package com.swayconnect.android.ui.more

import com.swayconnect.android.data.AppSettings
import com.swayconnect.android.data.AppSettingsStore
import com.swayconnect.android.ui.theme.HapticLevel
import com.swayconnect.android.ui.theme.ThemeMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Manages local phone-side appearance, haptic, and motion preferences. */
internal class PreferencesController(private val store: AppSettingsStore) {
    private val mutableSettings = MutableStateFlow(store.load())

    val settings: StateFlow<AppSettings> = mutableSettings.asStateFlow()

    fun setThemeMode(mode: ThemeMode) = update { it.copy(themeMode = mode) }

    fun setHapticLevel(level: HapticLevel) = update { it.copy(hapticLevel = level) }

    fun setReduceMotion(enabled: Boolean) = update { it.copy(reduceMotion = enabled) }

    private fun update(transform: (AppSettings) -> AppSettings) {
        mutableSettings.update { current ->
            val next = transform(current)
            if (next != current) store.save(next)
            next
        }
    }
}
