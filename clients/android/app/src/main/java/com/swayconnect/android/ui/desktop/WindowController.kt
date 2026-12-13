package com.swayconnect.android.ui.desktop

import com.swayconnect.android.ui.ActionRunner
import com.swayconnect.android.ui.state.Sheet
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.protocol.MAX_WORKSPACE_NUMBER
import com.swayconnect.protocol.WindowLayout
import com.swayconnect.protocol.closeWindow
import com.swayconnect.protocol.moveToScratchpad
import com.swayconnect.protocol.moveWindowToNumber
import com.swayconnect.protocol.moveWindowToWorkspace
import com.swayconnect.protocol.setFloating
import com.swayconnect.protocol.setLayout
import com.swayconnect.protocol.showScratchpad
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The window actions of the desktop cards and sheets (docs/PROTOCOL.md 17.6 and 17.7). */
internal class WindowController(private val state: MutableStateFlow<UiState>, private val actions: ActionRunner) {
    fun focusWindow(windowId: Long) {
        actions.act(windowId) { it.focusWindow(windowId) }
    }

    fun enterFullscreen(windowId: Long) {
        actions.act(windowId) { it.setFullscreen(windowId, true) }
    }

    fun leaveFullscreen(windowId: Long) {
        actions.act(windowId) { it.setFullscreen(windowId, false) }
    }

    fun moveWindow(windowId: Long, workspaceId: Long) {
        actions.act(windowId) { it.moveWindowToWorkspace(windowId, workspaceId) }
    }

    /** Sway creates the workspace when none has [number]. */
    fun moveWindowToNumber(windowId: Long, number: Int) {
        require(number in 0..MAX_WORKSPACE_NUMBER) { "workspace number must be 0 to $MAX_WORKSPACE_NUMBER" }
        actions.act(windowId) { it.moveWindowToNumber(windowId, number) }
    }

    fun floatWindow(windowId: Long) {
        actions.act(windowId) { it.setFloating(windowId, true) }
    }

    fun tileWindow(windowId: Long) {
        actions.act(windowId) { it.setFloating(windowId, false) }
    }

    fun setWindowLayout(windowId: Long, layout: WindowLayout) {
        actions.act(windowId) { it.setLayout(windowId, layout) }
    }

    fun sendToScratchpad(windowId: Long) {
        actions.act(windowId) { it.moveToScratchpad(windowId) }
    }

    /** "Show" in the Scratchpad sheet. [scratchpadId] is an id of `desktop.scratchpad`, not of `windows`. */
    fun showScratchpadWindow(scratchpadId: Long) {
        actions.act(scratchpadId) { it.showScratchpad(scratchpadId) }
    }

    /** Close asks first (docs/PROTOCOL.md 17.7): this opens the confirm sheet, [confirmClose] sends. */
    fun askToCloseWindow(windowId: Long) {
        state.update { it.copy(sheet = Sheet.ConfirmClose(windowId)) }
    }

    /** The yes of the confirm sheet: closes the window that sheet names, and nothing without that sheet. */
    fun confirmClose() {
        val confirmed = state.value.sheet as? Sheet.ConfirmClose ?: return
        state.update { it.copy(sheet = null) }
        actions.act(confirmed.windowId) { it.closeWindow(confirmed.windowId) }
    }
}
