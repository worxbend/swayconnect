package com.swayconnect.android.ui.connection

import com.swayconnect.android.data.ProfileStore
import com.swayconnect.android.data.StoredPairing
import com.swayconnect.android.data.StoredPairingLostException
import com.swayconnect.android.ui.state.Screen
import com.swayconnect.android.ui.state.ServerSummary
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.android.ui.state.withCachedDesktop
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The pairing of this phone: its profile and key on disk, and the copy the connection uses. */
internal class PairingRepository(
    private val state: MutableStateFlow<UiState>,
    private val profiles: ProfileStore,
    private val snapshots: DesktopSnapshots,
    /** The name the pair form offers until the user types another. */
    val defaultDeviceName: String,
) {
    /** The stored pairing; null when this phone is not paired. */
    @Volatile var current: StoredPairing? = null
        private set

    /** The task to fall back to when a pairing attempt ends: the session of the stored pairing, or nothing. */
    fun fallbackTask(): Task = current?.let { Task.KeepSession(it) } ?: Task.Idle

    /** Reads the stored pairing at start. Null when there is none or it cannot be read; the screen says which. */
    fun load(): StoredPairing? {
        val pairing =
            try {
                profiles.load()
            } catch (e: StoredPairingLostException) {
                val error = "The stored pairing can no longer be read. Pair again."
                state.update { it.copy(screen = Screen.Pair, pair = it.pair.copy(error = error)) }
                return null
            }
        if (pairing == null) {
            state.update { it.copy(screen = Screen.Pair) }
            return null
        }
        adopt(pairing)
        snapshots.cached(pairing.profile.fp)?.let { cached ->
            // Only before the first live state: a session that is already up has the newer truth.
            state.update { if (it.desktop == null) it.withCachedDesktop(cached.desktop, cached.savedAtMs) else it }
        }
        return pairing
    }

    /** Replaces the stored pairing on disk. Call it only after `pairing.confirmed` (docs/PROTOCOL.md 5.4). */
    @Throws(IOException::class)
    fun save(pairing: StoredPairing) {
        profiles.save(pairing)
    }

    /** Makes [pairing] the stored one. [also] changes the same state update. */
    fun adopt(pairing: StoredPairing, also: (UiState) -> UiState = { it }) {
        current = pairing
        state.update {
            // A link that arrived while the profile was read keeps the pair screen in front.
            val screen = if (it.screen == Screen.Loading) Screen.Desktop else it.screen
            also(it.copy(screen = screen, server = ServerSummary.of(pairing.profile), unpaired = false, lostServerName = null, wrongKey = false))
        }
    }

    /** The owner's forget: the files go first, and the pairing stays when the phone refuses to delete them. */
    fun forget(): Boolean {
        if (!deleteFiles()) return false
        current = null
        return true
    }

    /**
     * docs/PROTOCOL.md 6.4: a revoked credential is forgotten and not sent again. It leaves the memory even
     * when the files resist, so that this run cannot offer the dead key once more.
     */
    fun forgetRevoked() {
        current = null
        deleteFiles()
    }

    /**
     * Deletes the profile, the key and the desktop snapshot (it may hold window titles). False when the phone
     * refuses; the notice line says so then.
     */
    private fun deleteFiles(): Boolean =
        try {
            snapshots.clear()
            profiles.clear()
            true
        } catch (e: IOException) {
            state.update { it.copy(notice = "The pairing could not be removed from this phone.") }
            false
        }
}
