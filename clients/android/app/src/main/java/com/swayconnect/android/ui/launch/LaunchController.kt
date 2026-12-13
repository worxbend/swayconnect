package com.swayconnect.android.ui.launch

import com.swayconnect.android.ui.ActionRunner
import com.swayconnect.android.ui.Background
import com.swayconnect.android.ui.monotonicMs
import com.swayconnect.android.ui.state.LaunchTarget
import com.swayconnect.android.ui.state.PendingControl
import com.swayconnect.android.ui.state.PendingLaunch
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.android.ui.state.withLaunchStarted
import com.swayconnect.android.ui.state.withLaunchTimedOut
import com.swayconnect.android.ui.state.withLauncherTarget
import com.swayconnect.protocol.Desktop
import com.swayconnect.protocol.Holder
import com.swayconnect.protocol.MAX_WORKSPACE_NUMBER
import com.swayconnect.protocol.Op
import com.swayconnect.protocol.launchApp
import com.swayconnect.protocol.openLauncher
import com.swayconnect.protocol.replaceUnsafe
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/** The Launch area: starting apps and the computer's launcher (docs/UX.md 8). */
internal class LaunchController(
    private val state: MutableStateFlow<UiState>,
    private val actions: ActionRunner,
    private val background: Background,
) {
    /**
     * Starts the app [entryId] of the `apps` state, on workspace [number] or, when null, on the computer's focused
     * workspace. After `ok` the app returns to Desktop with the ghost tile (docs/UX.md 8.2). A risky app needs the
     * user's hold first (17.19 item 18); the UI asks before it calls this.
     */
    fun launchApp(entryId: String, number: Int? = null) {
        require(number == null || number in 0..MAX_WORKSPACE_NUMBER) { "workspace number must be 0 to $MAX_WORKSPACE_NUMBER" }
        val before = state.value
        val app = before.apps?.state?.apps?.firstOrNull { it.entryId == entryId } ?: return
        val target =
            number?.let(LaunchTarget::Number)
                ?: before.desktop?.workspaces?.firstOrNull { it.focused }?.let { LaunchTarget.Workspace(it.id) }
                ?: return
        val known = before.desktop?.windows.orEmpty().map { it.id }.toSet()
        actions.actOn(PendingControl.Launch(entryId), Op.APP_LAUNCH) { session ->
            session.launchApp(entryId, number)
            val launch = PendingLaunch(entryId, app.name, app.icon, target, known, monotonicMs())
            state.update { it.withLaunchStarted(launch) }
            background.launch {
                delay(PendingLaunch.TIMEOUT_MS)
                state.update { it.withLaunchTimedOut(launch, "${replaceUnsafe(app.name)} did not open a window yet.") }
            }
        }
    }

    /**
     * The round ⌕ button: `launcher.open`. When this device holds the launcher and may type, Keys opens with the
     * launcher as its target; otherwise one line says it is open (docs/UX.md 8.2).
     */
    fun openComputerLauncher() {
        actions.actOn(PendingControl.Launcher, Op.LAUNCHER_OPEN) { session ->
            val alreadyOpen = session.openLauncher()
            state.update {
                val holder = !alreadyOpen || it.session?.state?.launcher?.holder == Holder.THIS_DEVICE
                if (holder && actions.canCall(Op.INPUT_TEXT, it)) it.withLauncherTarget() else it.copy(notice = LAUNCHER_IS_OPEN)
            }
        }
    }

    private companion object {
        const val LAUNCHER_IS_OPEN = "Fuzzel is open on the computer."
    }
}
