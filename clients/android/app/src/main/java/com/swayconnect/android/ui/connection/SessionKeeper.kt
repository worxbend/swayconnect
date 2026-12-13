package com.swayconnect.android.ui.connection

import com.swayconnect.android.data.StoredPairing
import com.swayconnect.android.ui.state.ConnectionStatus
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.protocol.ByeReaction
import com.swayconnect.protocol.HandshakeException
import com.swayconnect.protocol.PinMismatchException
import com.swayconnect.protocol.RejectCode
import com.swayconnect.protocol.RejectedException
import com.swayconnect.protocol.SessionEnd
import com.swayconnect.protocol.SwayConnectClient
import com.swayconnect.protocol.replaceUnsafe
import java.io.IOException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Keeps the session of the stored pairing: it reconnects with backoff and decides when not to (docs/PROTOCOL.md 13). */
internal class SessionKeeper(
    private val state: MutableStateFlow<UiState>,
    private val client: SwayConnectClient,
    private val pairings: PairingRepository,
    private val presenter: SessionPresenter,
) {
    private sealed interface SessionOutcome {
        /** The computer revoked this device or does not know it. Reconnecting cannot help. */
        data object Unpaired : SessionOutcome

        /** The computer answers, but refuses this client for a reason that a retry does not change. */
        class Refused(val problem: String) : SessionOutcome

        class Lost(val problem: String, val afterWelcome: Boolean) : SessionOutcome

        /** The computer presented another certificate than the paired one. No auto-retry (docs/UX.md 16). */
        data object WrongKey : SessionOutcome

        /** `bye` `scopes_changed`: connect again at once, without backoff (docs/PROTOCOL.md 17.15). */
        data object ScopesChanged : SessionOutcome
    }

    /**
     * Connects [pairing] again and again until the caller is cancelled. Returns only when the computer no longer
     * knows this device; the pairing is forgotten by then.
     */
    suspend fun keep(pairing: StoredPairing) {
        var backoffMs = INITIAL_BACKOFF_MS
        while (true) {
            state.update { it.copy(connection = ConnectionStatus.Connecting) }
            when (val outcome = runOneSession(pairing)) {
                SessionOutcome.Unpaired -> {
                    forgetRevoked()
                    return
                }
                is SessionOutcome.Refused -> {
                    state.update {
                        it.copy(connection = ConnectionStatus.Disconnected, connectionProblem = outcome.problem)
                    }
                    // No reconnect loop: the same frame would be refused again. The task stays, so
                    // the next start of the activity asks once more.
                    awaitCancellation()
                }
                SessionOutcome.WrongKey -> {
                    state.update { it.copy(connection = ConnectionStatus.Disconnected, wrongKey = true) }
                    // Not retried: another certificate is a possible impersonation, not an outage. The next
                    // start of the activity asks once more, as for a refusal.
                    awaitCancellation()
                }
                SessionOutcome.ScopesChanged -> backoffMs = INITIAL_BACKOFF_MS
                is SessionOutcome.Lost -> {
                    if (outcome.afterWelcome) backoffMs = INITIAL_BACKOFF_MS
                    state.update {
                        it.copy(connection = ConnectionStatus.Backoff, connectionProblem = outcome.problem)
                    }
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
                }
            }
        }
    }

    /** docs/PROTOCOL.md 6.4: the computer no longer knows this device. */
    private fun forgetRevoked() {
        pairings.forgetRevoked()
        state.update {
            it.copy(
                unpaired = true,
                lostServerName = it.server?.name,
                connectionProblem = null,
                server = null,
                session = null,
                audio = null,
                media = null,
                apps = null,
                keys = null,
            )
        }
    }

    private suspend fun runOneSession(pairing: StoredPairing): SessionOutcome =
        try {
            when (val end = client.runSession(pairing.profile, pairing.key) { presenter.show(it, pairing.profile.fp) }) {
                is SessionEnd.ByServer ->
                    when (ByeReaction.of(end.code)) {
                        ByeReaction.FORGET -> SessionOutcome.Unpaired
                        ByeReaction.RECONNECT_NOW -> SessionOutcome.ScopesChanged
                        ByeReaction.RECONNECT_BACKOFF -> {
                            val problem = "The computer closed the connection (${replaceUnsafe(end.code)})."
                            SessionOutcome.Lost(problem, afterWelcome = true)
                        }
                    }
                is SessionEnd.Lost, SessionEnd.PairingConfirmed ->
                    SessionOutcome.Lost("The connection was lost.", afterWelcome = true)
            }
        } catch (e: PinMismatchException) {
            // Its own error, not a network failure (docs/DESIGN.md 8.4). Nothing was sent.
            SessionOutcome.WrongKey
        } catch (e: RejectedException) {
            if (e.code == RejectCode.AUTH_FAILED) {
                SessionOutcome.Unpaired
            } else {
                // Every other code, known or not, means that the same `auth` is refused again
                // (docs/PROTOCOL.md 5.2 and 13.2 rule 5).
                SessionOutcome.Refused(ConnectionProblems.rejection(e.code))
            }
        } catch (e: HandshakeException) {
            // Among others: `hello` offers no version this app speaks. No `auth` was sent then.
            SessionOutcome.Refused(ConnectionProblems.HANDSHAKE)
        } catch (e: IOException) {
            SessionOutcome.Lost("The computer cannot be reached.", afterWelcome = false)
        } finally {
            presenter.ended()
        }

    private companion object {
        const val INITIAL_BACKOFF_MS = 1_000L
        const val MAX_BACKOFF_MS = 30_000L
    }
}
