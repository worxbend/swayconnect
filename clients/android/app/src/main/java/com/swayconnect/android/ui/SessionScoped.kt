package com.swayconnect.android.ui

import com.swayconnect.protocol.Session

/** A part of the app that lives with the one live session: told when a session reaches `welcome` and when it ends. */
internal interface SessionScoped {
    fun sessionStarted(session: Session)

    fun sessionEnded()
}
