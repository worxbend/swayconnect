package com.swayconnect.android.ui.connection

import com.swayconnect.android.data.IconCache
import com.swayconnect.android.data.IconFetch
import com.swayconnect.android.ui.SessionScoped
import com.swayconnect.android.ui.state.ConnectionStatus
import com.swayconnect.android.ui.state.Granted
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.android.ui.state.withAppsStale
import com.swayconnect.android.ui.state.withAudioStale
import com.swayconnect.android.ui.state.withDesktopStale
import com.swayconnect.android.ui.state.withMediaStale
import com.swayconnect.android.ui.state.withSessionStale
import com.swayconnect.protocol.Op
import com.swayconnect.protocol.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** Shows one live session on the screen: from `welcome` until it ends, and the stale state after. */
internal class SessionPresenter(
    private val state: MutableStateFlow<UiState>,
    private val scoped: List<SessionScoped>,
    private val follower: StateFollower,
    private val icons: IconCache<*>?,
) {
    /** Runs next to the reader of a session, after `welcome`, until the session ends. [fp] names its pairing. */
    suspend fun show(session: Session, fp: String) {
        scoped.forEach { it.sessionStarted(session) }
        val welcome = session.welcome
        val granted = Granted.of(welcome)
        state.update {
            // The notice of an action belongs to the connection that carried the action.
            it.copy(connection = ConnectionStatus.Ready, connectionProblem = null, granted = granted, notice = null, wrongKey = false)
        }
        if (icons != null && Op.ICON_GET in welcome.ops) {
            val fetch: IconFetch = session::iconGet
            icons.attach(fetch)
            try {
                follower.follow(session, fp)
            } finally {
                icons.detach(fetch)
            }
        } else {
            follower.follow(session, fp)
        }
    }

    /** The session ended, however it ended: nothing is sent any more and the shown state turns stale. */
    fun ended() {
        scoped.forEach { it.sessionEnded() }
        state.update {
            it.withDesktopStale().withSessionStale().withAudioStale().withMediaStale().withAppsStale().copy(pendingControl = null)
        }
    }
}
