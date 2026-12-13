package com.swayconnect.android.ui.connection

import com.swayconnect.android.ui.desktop.DesktopNavigator
import com.swayconnect.android.ui.monotonicMs
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.android.ui.state.msUntilCountdownTick
import com.swayconnect.android.ui.state.withApps
import com.swayconnect.android.ui.state.withAudio
import com.swayconnect.android.ui.state.withClock
import com.swayconnect.android.ui.state.withDesktop
import com.swayconnect.android.ui.state.withKeysFollowingDesktop
import com.swayconnect.android.ui.state.withKeysFollowingSession
import com.swayconnect.android.ui.state.withMedia
import com.swayconnect.android.ui.state.withSession
import com.swayconnect.protocol.RequestFailedException
import com.swayconnect.protocol.Session
import com.swayconnect.protocol.Topic
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch

/** Follows the topics of a live session into the screen state, and feeds the desktop cache. */
internal class StateFollower(
    private val state: MutableStateFlow<UiState>,
    private val navigator: DesktopNavigator,
    private val snapshots: DesktopSnapshots,
) {
    /**
     * Subscribes to `desktop`, and to `session`, `audio`, `media` and `apps` when the server offers them
     * (docs/PROTOCOL.md 17.1 rule 2), in one request. Follows them until the caller is cancelled.
     * [fp] names the pairing whose desktop is cached.
     */
    suspend fun follow(session: Session, fp: String) {
        val offered = OPTIONAL_TOPICS.filter { it in session.welcome.topics }
        try {
            session.subscribe(listOf(Topic.DESKTOP) + offered)
        } catch (e: RequestFailedException) {
            // The session stays open; this device simply may not read the state.
            state.update { it.copy(notice = "The computer does not let this device read the desktop.") }
            return
        }
        coroutineScope {
            if (Topic.SESSION in offered) {
                launch { follow(session.sessionState) { state, next -> state.withSession(next, monotonicMs()).withKeysFollowingSession() } }
            }
            if (Topic.AUDIO in offered) launch { follow(session.audio, UiState::withAudio) }
            if (Topic.MEDIA in offered) launch { follow(session.media, UiState::withMedia) }
            if (Topic.APPS in offered) launch { follow(session.apps, UiState::withApps) }
            followDesktopStates(session, fp)
        }
    }

    /**
     * Moves [UiState.clockMs] each time the shown countdown changes: per minute, per second in the last minute
     * (docs/UX.md 10.2). It sleeps while nothing counts down and starts again with each new `session` state.
     */
    suspend fun runCountdown() {
        state
            .map { it.session?.let { view -> view.keepAwakeEndsAtMs to view.cooldownEndsAtMs } }
            .distinctUntilChanged()
            .collectLatest {
                while (true) {
                    val waitMs = state.updateAndGet { it.withClock(monotonicMs()) }.msUntilCountdownTick() ?: break
                    delay(waitMs)
                }
            }
    }

    private suspend fun <T : Any> follow(topic: StateFlow<T?>, apply: (UiState, T) -> UiState) {
        topic.collect { next -> if (next != null) state.update { apply(it, next) } }
    }

    private suspend fun followDesktopStates(session: Session, fp: String) {
        val keepTitles = SCOPE_TITLES in session.welcome.scopes
        session.desktop.collect { desktop ->
            if (desktop == null) return@collect
            val seenAtMs = System.currentTimeMillis()
            state.update {
                val follow = navigator.allowsFollow(ownRequestPending = it.pendingTargetId != null)
                it.withDesktop(desktop, follow, seenAtMs).withKeysFollowingDesktop()
            }
            snapshots.offer(fp, desktop, seenAtMs, keepTitles)
        }
    }

    private companion object {
        const val SCOPE_TITLES = "state.titles"
        val OPTIONAL_TOPICS = listOf(Topic.SESSION, Topic.AUDIO, Topic.MEDIA, Topic.APPS)
    }
}
