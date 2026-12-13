package com.swayconnect.android.ui.more

import com.swayconnect.android.data.AppSettings
import com.swayconnect.android.data.InMemorySettingsStore
import com.swayconnect.android.data.SharedPrefsSettingsStore
import com.swayconnect.android.ui.theme.HapticLevel
import com.swayconnect.android.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreferencesControllerTest {

    @Test
    fun loadsInitialSettingsAndPersistsUpdates() {
        val store = InMemorySettingsStore(AppSettings(ThemeMode.Dark, HapticLevel.Subtle, reduceMotion = false))
        val controller = PreferencesController(store)

        assertEquals(ThemeMode.Dark, controller.settings.value.themeMode)
        assertEquals(HapticLevel.Subtle, controller.settings.value.hapticLevel)
        assertFalse(controller.settings.value.reduceMotion)

        controller.setThemeMode(ThemeMode.Light)
        controller.setHapticLevel(HapticLevel.Off)
        controller.setReduceMotion(true)

        val expected = AppSettings(ThemeMode.Light, HapticLevel.Off, reduceMotion = true)
        assertEquals(expected, controller.settings.value)
        assertEquals(expected, store.load())
    }

    @Test
    fun unknownStoredValuesFallBackToDefaults() {
        assertEquals(ThemeMode.System, SharedPrefsSettingsStore.parseThemeMode(null))
        assertEquals(ThemeMode.System, SharedPrefsSettingsStore.parseThemeMode("Unknown"))
        assertEquals(ThemeMode.Dark, SharedPrefsSettingsStore.parseThemeMode("Dark"))

        assertEquals(HapticLevel.Full, SharedPrefsSettingsStore.parseHapticLevel(null))
        assertEquals(HapticLevel.Full, SharedPrefsSettingsStore.parseHapticLevel("Invalid"))
        assertEquals(HapticLevel.Subtle, SharedPrefsSettingsStore.parseHapticLevel("Subtle"))
        assertTrue(SharedPrefsSettingsStore.parseHapticLevel("Off") == HapticLevel.Off)
    }
}
