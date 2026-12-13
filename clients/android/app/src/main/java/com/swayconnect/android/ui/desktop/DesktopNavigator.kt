package com.swayconnect.android.ui.desktop

import com.swayconnect.android.ui.ActionRunner
import com.swayconnect.android.ui.Background
import com.swayconnect.android.ui.SessionScoped
import com.swayconnect.android.ui.monotonicMs
import com.swayconnect.android.ui.state.DriveController
import com.swayconnect.android.ui.state.DriveMode
import com.swayconnect.android.ui.state.PagerFacts
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.android.ui.state.followChip
import com.swayconnect.android.ui.state.isDriving
import com.swayconnect.protocol.ErrorCode
import com.swayconnect.protocol.Op
import com.swayconnect.protocol.RequestFailedException
import com.swayconnect.protocol.Session
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The desktop pager: which workspace the phone shows, Drive mode (docs/UX.md 5.5) and the follow-focus guard. */
internal class DesktopNavigator(
    private val state: MutableStateFlow<UiState>,
    private val actions: ActionRunner,
    private val background: Background,
) : SessionScoped {
    /** Guarded by itself. */
    private val drive = DriveController()

    @Volatile private var driveJob: Job? = null

    @Volatile private var pagerFacts = PagerFacts()

    /** Whether a new desktop state may move the pager to the computer's workspace. */
    fun allowsFollow(ownRequestPending: Boolean): Boolean = pagerFacts.allowsFollow(ownRequestPending, monotonicMs())

    override fun sessionStarted(session: Session) = Unit

    /** The connection ended: a waiting Drive settle is dropped. */
    override fun sessionEnded() {
        driveJob?.cancel()
    }

    /** The Drive / Browse pill. A waiting settle is dropped when Drive turns off. */
    fun setDriveMode(mode: DriveMode) {
        if (mode == DriveMode.Browse) driveJob?.cancel()
        state.update { it.copy(drive = mode) }
    }

    fun clearDrivePaused() {
        state.update { it.copy(drivePaused = false) }
    }

    /** Selects the workspace whose windows are listed, and focuses it when the computer offers that. Used by the v1 screen. */
    fun selectWorkspace(workspaceId: Long) {
        state.update { it.copy(selectedWorkspaceId = workspaceId) }
        showOnComputer(workspaceId)
    }

    /** "Show on computer" (Browse mode) and the workspace sheet: focuses [workspaceId] on the computer. */
    fun showOnComputer(workspaceId: Long) {
        if (state.value.granted?.ops?.contains(Op.WORKSPACE_FOCUS) == true) {
            actions.act(workspaceId) { it.focusWorkspace(workspaceId) }
        }
    }

    /** A finger went down on, or came up from, the pager or the card row. Feeds the follow-focus guard. */
    fun onPagerTouch(down: Boolean) {
        pagerFacts = pagerFacts.copy(fingerDown = down, lastTouchAtMs = monotonicMs())
    }

    /** TalkBack's touch exploration turned on or off. While on, the pager never follows the computer. */
    fun onTouchExplorationChanged(enabled: Boolean) {
        pagerFacts = pagerFacts.copy(touchExploration = enabled)
    }

    /** A user drag of the pager or of the card row began (`DragInteraction.Start`). Never for a programmatic scroll. */
    fun onUserDrag() {
        val shownId = state.value.selectedWorkspaceId
        synchronized(drive) { drive.userDrag(shownId) }
    }

    /**
     * A tap on a workspace card: the phone shows it, and the settle that follows counts as user-initiated.
     * A tap on the card that is already shown settles at once, since the pager does not move.
     */
    fun onCardTap(workspaceId: Long) {
        synchronized(drive) { drive.cardTap() }
        val alreadyShown = state.value.selectedWorkspaceId == workspaceId
        state.update { it.copy(selectedWorkspaceId = workspaceId) }
        if (alreadyShown) onPageSettled(workspaceId)
    }

    /**
     * The pager settled on [workspaceId], read from the pages at settle time. Call it after every scroll that
     * stops, programmatic or not. In Drive mode a user-initiated settle that holds for 250ms sends one
     * `workspace.focus` (docs/UX.md 5.5).
     */
    fun onPageSettled(workspaceId: Long) {
        state.update { it.copy(selectedWorkspaceId = workspaceId) }
        synchronized(drive) { drive.settled(workspaceId, monotonicMs()) }
        driveJob?.cancel()
        driveJob =
            background.launch {
                delay(DriveController.HOLD_MS)
                driveDueFocus()
            }
    }

    /** A tap on "Computer moved to N": the phone shows the computer's workspace. It sends nothing. */
    fun followMovedChip() {
        state.update { it.followChip() }
    }

    fun dismissListHint() {
        state.update { it.copy(listHintDismissed = true) }
    }

    fun dismissMovedChip() {
        state.update { it.copy(followFocusChip = null) }
    }

    private fun driveDueFocus() {
        val current = state.value
        val focusedId = current.desktop?.workspaces?.firstOrNull { it.focused }?.id
        val pageIds = current.desktop?.workspaces?.map { it.id }.orEmpty()
        val target = synchronized(drive) { drive.due(monotonicMs(), current.selectedWorkspaceId, focusedId, pageIds) }
        if (target == null || !current.isDriving) return
        actions.act(target, ::driveRefusal) { it.focusWorkspace(target) }
    }

    /** docs/UX.md 5.5 rules 4 and 5. Drive never retries. */
    private fun driveRefusal(state: UiState, failure: RequestFailedException): UiState =
        when (failure.code) {
            ErrorCode.RATE_LIMITED, ErrorCode.READ_ONLY -> state.copy(drivePaused = true)
            UNSUPPORTED_TARGET -> state.copy(notice = "This workspace cannot be shown from the phone.")
            else -> actions.refusal(state, failure)
        }
    private companion object {
        const val UNSUPPORTED_TARGET = "unsupported_target"
    }
}
