package com.swayconnect.android.ui.shell

import com.swayconnect.android.ui.state.Area
import com.swayconnect.android.ui.state.Screen
import com.swayconnect.android.ui.state.Sheet
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.android.ui.state.ViewMode
import com.swayconnect.android.ui.state.withArea
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Where the user is: the screen, the area of the pill navigation, the open sheet and Back (docs/UX.md 2). */
internal class ShellNavigator(private val state: MutableStateFlow<UiState>) {
    fun showPairScreen() {
        state.update { it.copy(screen = Screen.Pair) }
    }

    fun showDesktop() {
        state.update { if (it.server == null) it else it.copy(screen = Screen.Desktop) }
    }

    /** A tap on the pill navigation. An open sheet closes; opening Keys captures the focused window as its target. */
    fun selectArea(area: Area) {
        state.update { it.withArea(area) }
    }

    fun openSheet(sheet: Sheet) {
        state.update { it.copy(sheet = sheet) }
    }

    fun closeSheet() {
        state.update { it.copy(sheet = null) }
    }

    /**
     * Back (docs/UX.md 2 rule 2): closes the sheet, else returns to Desktop. False on Desktop with no sheet:
     * the app leaves Back to the system then.
     */
    fun goBack(): Boolean {
        val before = state.value
        return when {
            before.sheet != null -> true.also { closeSheet() }
            before.area != Area.Desktop -> true.also { selectArea(Area.Desktop) }
            else -> false
        }
    }

    fun setViewMode(mode: ViewMode) {
        state.update { it.copy(viewMode = mode) }
    }
}
