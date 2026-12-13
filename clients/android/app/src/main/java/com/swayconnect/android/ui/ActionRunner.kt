package com.swayconnect.android.ui

import com.swayconnect.android.ui.state.PendingControl
import com.swayconnect.android.ui.state.Refusal
import com.swayconnect.android.ui.state.Sheet
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.protocol.RequestFailedException
import com.swayconnect.protocol.Session
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * Sends the actions of every screen area over the live [session] and keeps their spinners and refusals in [state].
 * An action is never sent again on its own (docs/PROTOCOL.md section 11).
 */
internal class ActionRunner(private val state: MutableStateFlow<UiState>, private val background: Background) : SessionScoped {
    /** The session of the current connection; null while there is none, and then no action is sent. */
    @Volatile var session: Session? = null
        private set

    override fun sessionStarted(session: Session) {
        this.session = session
    }

    override fun sessionEnded() {
        session = null
    }

    /** Where the spinner of an action lives: the sway id space, or [UiState.pendingControl]. */
    private sealed interface Spinner {
        fun isOn(state: UiState): Boolean

        fun on(state: UiState): UiState

        /** Ends only this spinner: a later action may wait by now. */
        fun off(state: UiState): UiState

        class Target(private val id: Long) : Spinner {
            override fun isOn(state: UiState) = state.pendingTargetId == id

            override fun on(state: UiState) = state.copy(pendingTargetId = id)

            override fun off(state: UiState) = if (isOn(state)) state.copy(pendingTargetId = null) else state
        }

        class Control(private val control: PendingControl) : Spinner {
            override fun isOn(state: UiState) = state.pendingControl == control

            override fun on(state: UiState) = state.copy(pendingControl = control)

            override fun off(state: UiState) = if (isOn(state)) state.copy(pendingControl = null) else state
        }
    }

    fun act(
        targetId: Long,
        onRefused: (UiState, RequestFailedException) -> UiState = ::refusal,
        send: suspend (Session) -> Unit,
    ) = act(Spinner.Target(targetId), onRefused, send)

    /** An action of the M2b areas: sent only when `welcome.ops` lists [op] (docs/PROTOCOL.md 17.1 rule 2). */
    fun actOn(control: PendingControl, op: String, send: suspend (Session) -> Unit) {
        if (canCall(op)) act(Spinner.Control(control), ::refusal, send)
    }

    fun canCall(op: String, state: UiState = this.state.value): Boolean = state.granted?.ops?.contains(op) == true

    /** docs/UX.md 16: one plain line per code, or the Locked sheet for `forbidden`. Never the raw wire code. */
    fun refusal(state: UiState, failure: RequestFailedException): UiState {
        val detail = failure.detail
        return when (val refusal = Refusal.of(failure.code, detail.stringAt("scope"), detail.longAt("retry_after_ms"))) {
            is Refusal.Line -> state.copy(notice = refusal.text)
            is Refusal.Locked -> state.copy(sheet = Sheet.Locked(refusal.scope))
        }
    }

    /**
     * Sends one action. The target shows a spinner until the answer or the next state arrives,
     * whichever is first, and a tap on a target that still waits sends nothing.
     */
    private fun act(spinner: Spinner, onRefused: (UiState, RequestFailedException) -> UiState, send: suspend (Session) -> Unit) {
        val session = session ?: return
        if (spinner.isOn(state.value)) return
        state.update { spinner.on(it).copy(notice = null) }
        background.launch {
            // RequestFailedException is an IOException: the server answered with a refusal.
            val failure: IOException? =
                try {
                    send(session)
                    null
                } catch (e: IOException) {
                    e
                }
            state.update {
                // A later action may wait by now: this answer ends only its own spinner and wipes no other notice.
                val answered = spinner.off(it)
                when (failure) {
                    null -> answered
                    is RequestFailedException -> onRefused(answered, failure)
                    else -> answered.copy(notice = Refusal.NO_ANSWER)
                }
            }
        }
    }
}

/** A string member of an untrusted `detail` object; null when absent or of another type. */
internal fun JsonObject?.stringAt(name: String): String? = (this?.get(name) as? JsonPrimitive)?.takeIf { it.isString }?.content

/** A whole-number member of an untrusted `detail` object; null when absent, not a number or out of range. */
internal fun JsonObject?.longAt(name: String): Long? = (this?.get(name) as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
