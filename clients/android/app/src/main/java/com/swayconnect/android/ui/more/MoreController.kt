package com.swayconnect.android.ui.more

import com.swayconnect.android.ui.ActionRunner
import com.swayconnect.android.ui.state.ServerTarget
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.protocol.KEEP_AWAKE_MIN_DURATION_S
import com.swayconnect.protocol.keepAwakeOff
import com.swayconnect.protocol.keepAwakeOn
import com.swayconnect.protocol.lockScreen
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The computer-wide actions of the More area: keep awake and lock (docs/UX.md 10). */
internal class MoreController(private val state: MutableStateFlow<UiState>, private val actions: ActionRunner) {
    /**
     * Starts keep-awake or replaces its expiry (docs/UX.md 10.2). [durationS] null takes the server's default;
     * otherwise it is one of the duration sheet's choices, at least [KEEP_AWAKE_MIN_DURATION_S].
     */
    fun keepAwakeOn(durationS: Long? = null) {
        require(durationS == null || durationS >= KEEP_AWAKE_MIN_DURATION_S) { "keep-awake lasts at least a minute" }
        actions.act(ServerTarget.KEEP_AWAKE) { it.keepAwakeOn(durationS) }
    }

    fun keepAwakeOff() {
        actions.act(ServerTarget.KEEP_AWAKE) { it.keepAwakeOff() }
    }

    /** The Lock tile and the round lock button. No confirm: locking is the safe direction (docs/UX.md 10.3). */
    fun lockComputer() {
        actions.act(ServerTarget.LOCK) { session ->
            if (session.lockScreen()) state.update { it.copy(notice = ALREADY_LOCKED) }
        }
    }

    private companion object {
        const val ALREADY_LOCKED = "Already locked."
    }
}
