package com.swayconnect.android.ui.connection

import com.swayconnect.protocol.RejectCode
import com.swayconnect.protocol.replaceUnsafe

/** The lines a failed connection shows, shared by pairing and the session. */
internal object ConnectionProblems {
    const val HANDSHAKE = "The computer did not complete the handshake correctly."

    fun rejection(code: String): String =
        if (code == RejectCode.UNSUPPORTED_VERSION) {
            "The computer speaks another protocol version."
        } else {
            "The computer refused the connection (${replaceUnsafe(code)})."
        }
}
