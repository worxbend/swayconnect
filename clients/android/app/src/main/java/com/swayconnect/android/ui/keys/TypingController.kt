package com.swayconnect.android.ui.keys

import com.swayconnect.android.ui.ActionRunner
import com.swayconnect.android.ui.longAt
import com.swayconnect.android.ui.state.Area
import com.swayconnect.android.ui.state.PendingControl
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.android.ui.state.withArea
import com.swayconnect.android.ui.state.withInputRefusal
import com.swayconnect.android.ui.state.withKeysRefusalCleared
import com.swayconnect.android.ui.state.withKeysTarget
import com.swayconnect.android.ui.state.withModifierToggled
import com.swayconnect.android.ui.state.withModifiersReleased
import com.swayconnect.android.ui.state.withPrivateMode
import com.swayconnect.android.ui.state.withTargetFromRefusal
import com.swayconnect.android.ui.state.withTyped
import com.swayconnect.protocol.Desktop
import com.swayconnect.protocol.ErrorCode
import com.swayconnect.protocol.InputKey
import com.swayconnect.protocol.InputRefusal
import com.swayconnect.protocol.InputTarget
import com.swayconnect.protocol.InputText
import com.swayconnect.protocol.KeyModifier
import com.swayconnect.protocol.Op
import com.swayconnect.protocol.RequestFailedException
import com.swayconnect.protocol.Session
import com.swayconnect.protocol.pressKey
import com.swayconnect.protocol.typeText
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The Keys area: the target, typing and special keys (docs/UX.md 9, docs/PROTOCOL.md 17.13). */
internal class TypingController(private val state: MutableStateFlow<UiState>, private val actions: ActionRunner) {
    /** Desktop's "Type" on [windowId]: Keys opens with that window as its target. */
    fun typeInto(windowId: Long) {
        state.update { it.withArea(Area.Keys, windowId) }
    }

    /** The target picker; [InputTarget.Launcher] only while `launcherOffered`. */
    fun selectKeysTarget(target: InputTarget) {
        state.update { it.withKeysTarget(target) }
    }

    fun setPrivateMode(enabled: Boolean) {
        state.update { it.withPrivateMode(enabled) }
    }

    fun toggleModifier(modifier: KeyModifier) {
        state.update { it.withModifierToggled(modifier) }
    }

    /**
     * Send (docs/UX.md 9.2). [parts] are the composer's text cut by `TextSplit`: each one passes [InputText.isValid].
     * They go in order and stop at the first error; `keys.typed` then says how much arrived. With [thenReturn] a
     * `Return` follows only when every part arrived.
     */
    fun sendText(parts: List<String>, thenReturn: Boolean) {
        require(parts.isNotEmpty() && parts.all(InputText::isValid)) { "every part must pass InputText.isValid" }
        val target = state.value.keys?.target ?: return
        if (thenReturn && !actions.canCall(Op.INPUT_KEY)) return
        actions.actOn(PendingControl.Typing, Op.INPUT_TEXT) { session ->
            if (typeParts(session, target, parts) && thenReturn) pressOrRefuse(session, target, InputKey.RETURN, emptySet())
        }
    }

    /**
     * A special key or shortcut: [key] with [modifiers] and the armed sticky modifiers, which are released by it.
     * Ctrl+Alt with a function key switches the computer's terminal: it is not sent.
     */
    fun pressKey(key: InputKey, modifiers: Set<KeyModifier> = emptySet()) {
        val before = state.value
        val keys = before.keys ?: return
        val target = keys.target ?: return
        if (before.pendingControl == PendingControl.Typing || !actions.canCall(Op.INPUT_KEY)) return
        val held = keys.sticky + modifiers
        state.update { it.withModifiersReleased() }
        if (key.isFunctionKey && KeyModifier.CTRL in held && KeyModifier.ALT in held) {
            state.update { it.copy(notice = TERMINAL_SWITCH_REFUSED) }
            return
        }
        actions.actOn(PendingControl.Typing, Op.INPUT_KEY) { session -> pressOrRefuse(session, target, key, held) }
    }

    /** "Type there" after `focus_changed`. */
    fun typeThere() {
        state.update { it.withTargetFromRefusal() }
    }

    /** "Back to Alacritty" after `focus_changed`: focuses the target window again, then typing may go on. */
    fun focusKeysTarget() {
        val target = state.value.keys?.target as? InputTarget.Window ?: return
        actions.actOn(PendingControl.Typing, Op.WINDOW_FOCUS) { session ->
            session.focusWindow(target.windowId)
            state.update { it.withKeysRefusalCleared() }
        }
    }

    fun dismissKeysRefusal() {
        state.update { it.withKeysRefusalCleared() }
    }

    /** Types [parts] in order and records how much arrived. False when a refusal of 17.13 stopped it. */
    private suspend fun typeParts(session: Session, target: InputTarget, parts: List<String>): Boolean {
        val totalChars = parts.sumOf { it.codePointCount(0, it.length).toLong() }
        var deliveredChars = 0L
        var refusal: InputRefusal? = null
        try {
            for (part in parts) deliveredChars += typePacedPart(session, target, part)
        } catch (e: RequestFailedException) {
            // Another code goes to the refusal line of ActionRunner.act; a broken detail reads as no answer. Both after the record.
            val stopped = InputRefusal.of(e) ?: throw e
            refusal = stopped
            deliveredChars += stopped.deliveredChars
        } finally {
            val stoppedBy = refusal
            state.update { it.withTyped(deliveredChars, totalChars, stoppedBy) }
        }
        return refusal == null
    }

    /**
     * One part. After `rate_limited` it waits `detail.retry_after_ms` once and sends the part again, under the same
     * Typing spinner: the refused part was not delivered, so nothing that ran is sent twice (PROTOCOL 11). A long
     * paste thus outlasts the burst of the `input_text` class (17.14) instead of failing after about 4 KB.
     */
    private suspend fun typePacedPart(session: Session, target: InputTarget, part: String): Long =
        try {
            session.typeText(target, part)
        } catch (e: RequestFailedException) {
            if (e.code != ErrorCode.RATE_LIMITED) throw e
            delay((e.detail.longAt("retry_after_ms") ?: TYPING_RETRY_DEFAULT_MS).coerceIn(0L, TYPING_RETRY_MAX_MS))
            session.typeText(target, part)
        }

    private suspend fun pressOrRefuse(session: Session, target: InputTarget, key: InputKey, modifiers: Set<KeyModifier>) {
        try {
            session.pressKey(target, key, modifiers)
        } catch (e: RequestFailedException) {
            val refusal = InputRefusal.of(e) ?: throw e
            state.update { it.withInputRefusal(refusal) }
        }
    }

    private companion object {
        const val TERMINAL_SWITCH_REFUSED = "Ctrl+Alt with a function key would switch the computer's terminal."

        /** The `input_text` refill (17.14), when a `rate_limited` answer names no wait. */
        const val TYPING_RETRY_DEFAULT_MS = 1_000L

        /** The longest wait a server hint may ask for: the per-minute character budget. */
        const val TYPING_RETRY_MAX_MS = 60_000L
    }
}
