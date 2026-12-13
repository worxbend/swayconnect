package com.swayconnect.android.ui.connection

import com.swayconnect.android.data.StoredPairing
import com.swayconnect.protocol.PairingUri

/** What the connection loop does. Changing it cancels the running connection. */
internal sealed interface Task {
    data object Idle : Task

    // Not data classes: instances are compared by identity, and a generated toString would print secrets.
    class Pairing(val uri: PairingUri, val deviceName: String) : Task

    class KeepSession(val pairing: StoredPairing) : Task
}
