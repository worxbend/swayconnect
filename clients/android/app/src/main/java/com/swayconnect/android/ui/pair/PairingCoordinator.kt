package com.swayconnect.android.ui.pair

import com.swayconnect.android.data.StoredPairing
import com.swayconnect.android.ui.Background
import com.swayconnect.android.ui.connection.ConnectionProblems
import com.swayconnect.android.ui.connection.PairingRepository
import com.swayconnect.android.ui.connection.Task
import com.swayconnect.android.ui.state.Area
import com.swayconnect.android.ui.state.NOT_A_PAIRING_LINK
import com.swayconnect.android.ui.state.PairForm
import com.swayconnect.android.ui.state.PairPhase
import com.swayconnect.android.ui.state.Screen
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.android.ui.state.withArea
import com.swayconnect.android.ui.state.withLink
import com.swayconnect.protocol.HandshakeException
import com.swayconnect.protocol.PairingNotConfirmedException
import com.swayconnect.protocol.PairingUriException
import com.swayconnect.protocol.PinMismatchException
import com.swayconnect.protocol.RejectCode
import com.swayconnect.protocol.RejectedException
import com.swayconnect.protocol.SessionEnd
import com.swayconnect.protocol.SwayConnectClient
import com.swayconnect.protocol.isDisplayLabel
import com.swayconnect.protocol.parsePairingUri
import com.swayconnect.protocol.replaceUnsafe
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * The pairing of this phone with a computer (docs/UX.md 11): the pair form, the attempt with its confirm code,
 * the stored pairing at start, and forgetting it.
 *
 * Five collaborators: the screen, the connection loop, the client, the stored pairing and the I/O dispatcher
 * that forgetting needs. Revisit when another use case needs the same group.
 */
internal class PairingCoordinator(
    private val state: MutableStateFlow<UiState>,
    private val task: MutableStateFlow<Task>,
    private val client: SwayConnectClient,
    private val pairings: PairingRepository,
    private val background: Background,
) {
    /** Reads the stored pairing at start and keeps its session. */
    fun loadStored() {
        val pairing = pairings.load() ?: return
        // Not a plain write: a pairing attempt that began while the profile was read keeps the
        // connection. The session follows when that attempt ends.
        task.compareAndSet(Task.Idle, Task.KeepSession(pairing))
    }

    /** A link from another app. It only fills the form. */
    fun onPairingLink(link: String) {
        state.update {
            if (it.pair.phase != PairPhase.Editing) {
                it
            } else {
                // An open "Replace?" dialog closes: it was answered for the link it was opened with.
                it.copy(screen = Screen.Pair, pair = it.pair.withLink(link).copy(confirmingReplace = false))
            }
        }
    }

    fun onLinkEdited(text: String) {
        editPair { it.withLink(text) }
    }

    fun onDeviceNameEdited(text: String) {
        editPair { it.copy(deviceName = text) }
    }

    /** The Pair button. With a stored pairing it first asks for the second confirmation. */
    fun requestPairing() {
        val form = state.value.pair
        if (form.phase != PairPhase.Editing) return
        if (!isDisplayLabel(form.deviceName)) {
            editPair { it.copy(error = "The device name needs 1 to 64 bytes and no control characters.") }
            return
        }
        if (pairings.current != null) editPair { it.copy(confirmingReplace = true) } else beginPairing(form)
    }

    fun confirmReplace() {
        val form = state.value.pair
        if (form.phase == PairPhase.Editing && form.confirmingReplace) beginPairing(form)
    }

    fun dismissReplace() {
        editPair { it.copy(confirmingReplace = false) }
    }

    /**
     * The form comes back at once. A connect that still blocks ends by itself in the background, and
     * the client closes what it returns.
     */
    fun cancelPairing() {
        val current = task.value
        if (current is Task.Pairing) endPairing(current, problem = null)
    }

    /** "Done" after a confirmed pairing: the Desktop area follows (UX 11 step 4), whatever area was shown before. */
    fun finishPairing() {
        state.update {
            if (it.pair.phase != PairPhase.Confirmed) {
                it
            } else {
                it.copy(screen = Screen.Desktop, pair = PairForm(deviceName = it.pair.deviceName)).withArea(Area.Desktop)
            }
        }
    }

    /** Removes the pairing from this phone. The computer keeps the device until it is revoked there. */
    fun forget() {
        background.launch {
            if (!pairings.forget()) return@launch
            task.value = Task.Idle
            state.value = UiState(pair = PairForm(deviceName = pairings.defaultDeviceName), screen = Screen.Pair)
        }
    }

    /** Runs the attempt of [request] until it is confirmed, refused or cancelled. */
    suspend fun pair(request: Task.Pairing) {
        try {
            val paired = client.pair(request.uri, request.deviceName, ::showConfirmCode)
            val pairing = StoredPairing(paired.profile, paired.key)
            // The old profile and key are replaced only here, after `pairing.confirmed`.
            try {
                pairings.save(pairing)
            } catch (e: IOException) {
                val problem =
                    "The computer accepted this device, but the key could not be stored on this phone. " +
                        "Revoke the device on the computer and pair again."
                endPairing(request, problem)
                return
            }
            // The pair screen stays for "What this phone can do" (UX 11 step 4). It reads the scopes from the
            // `welcome` of the new session, so nothing granted by a previous computer may stay. One update with
            // the new server: an observer of Confirmed must never see the previous computer's name.
            pairings.adopt(pairing) {
                it.copy(
                    pair = PairForm(deviceName = it.pair.deviceName, phase = PairPhase.Confirmed),
                    granted = null,
                    session = null,
                    audio = null,
                    media = null,
                    apps = null,
                    keys = null,
                    connectionProblem = null,
                )
            }
            task.value = Task.KeepSession(pairing)
        } catch (e: IOException) {
            endPairing(request, pairingProblem(e))
        }
    }

    private fun beginPairing(form: PairForm) {
        val uri =
            try {
                parsePairingUri(form.link.trim())
            } catch (e: PairingUriException) {
                editPair { it.copy(error = NOT_A_PAIRING_LINK, confirmingReplace = false) }
                return
            }
        editPair { it.copy(phase = PairPhase.Connecting, error = null, confirmingReplace = false) }
        task.value = Task.Pairing(uri, form.deviceName)
    }

    private fun showConfirmCode(code: String) {
        editPair {
            // Only a form that still waits takes the code: the user may have cancelled a moment ago.
            if (it.phase == PairPhase.Connecting) {
                it.copy(phase = PairPhase.AwaitingConfirmation, confirmCode = replaceUnsafe(code))
            } else {
                it
            }
        }
    }

    /**
     * Back to the form with [problem]. The link is dropped: its secret is single use and must not
     * outlive the attempt (docs/PROTOCOL.md section 4 rule 5).
     *
     * Only the first call for [request] changes anything. A cancelled attempt can still fail many
     * seconds later, and that must not wipe what the user typed since.
     */
    private fun endPairing(request: Task.Pairing, problem: String?) {
        if (!task.compareAndSet(request, pairings.fallbackTask())) return
        state.update { it.copy(pair = PairForm(deviceName = it.pair.deviceName, error = problem)) }
    }

    private fun pairingProblem(failure: IOException): String =
        when (failure) {
            is PinMismatchException ->
                "The computer presented a different certificate than the link names. Nothing was sent."
            is RejectedException ->
                if (failure.code == RejectCode.PAIRING_FAILED) {
                    "The computer refused the pairing. Open a new pairing window and use the new link."
                } else {
                    ConnectionProblems.rejection(failure.code)
                }
            is PairingNotConfirmedException ->
                if (failure.end is SessionEnd.Lost) {
                    // Also when Android closed the socket of this app in the background.
                    "The connection ended before the computer answered. Pair again and keep this app open until then."
                } else {
                    "The pairing was not confirmed on the computer."
                }
            is HandshakeException -> ConnectionProblems.HANDSHAKE
            else -> "The computer could not be reached."
        }

    private fun editPair(change: (PairForm) -> PairForm) {
        state.update { it.copy(pair = change(it.pair)) }
    }
}
