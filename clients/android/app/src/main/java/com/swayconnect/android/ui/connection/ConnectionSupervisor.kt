package com.swayconnect.android.ui.connection

import com.swayconnect.android.ui.pair.PairingCoordinator
import com.swayconnect.android.ui.state.ConnectionStatus
import com.swayconnect.android.ui.state.UiState
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The one connection of the app: it runs the task of the moment, a pairing attempt or the stored pairing's session. */
internal class ConnectionSupervisor(
    private val state: MutableStateFlow<UiState>,
    private val task: MutableStateFlow<Task>,
    private val pairing: PairingCoordinator,
    private val sessions: SessionKeeper,
) {
    /** A count, not a flag: a recreated activity may start before the old one has reported its stop. */
    private val startedActivities = MutableStateFlow(0)

    /**
     * Lets the session of the stored pairing live until the caller is cancelled. The activity calls
     * it inside `repeatOnLifecycle(STARTED)`, so the session closes when the app goes to the background.
     */
    suspend fun connectWhileStarted() {
        startedActivities.update { it + 1 }
        try {
            awaitCancellation()
        } finally {
            startedActivities.update { it - 1 }
        }
    }

    /**
     * Runs the task of the moment until the caller is cancelled. A session needs a started activity.
     * A pairing attempt does not: the first proof uses up its window on the computer, so a screen
     * timeout or a rotation while the owner answers must not end it.
     */
    suspend fun run() {
        task
            .combine(startedActivities) { current, started ->
                if (current is Task.KeepSession && started == 0) Task.Idle else current
            }
            .distinctUntilChanged()
            .collectLatest { current ->
                // collectLatest starts this block on the thread that delivers the next task, and a
                // socket read blocks its thread. Run inline, a session would hold that thread until
                // the connection ends by itself: no stop, no forget and no new pairing would reach it.
                coroutineScope { launch { runTask(current) } }
            }
    }

    /** Ends the wait between two connection attempts: the backoff grows to 30 s. */
    fun retryNow() {
        val waiting = task.value
        if (waiting is Task.KeepSession && state.value.connection == ConnectionStatus.Backoff) {
            // A new instance is a new task for the connection loop, which starts again at once.
            task.compareAndSet(waiting, Task.KeepSession(waiting.pairing))
        }
    }

    private suspend fun runTask(current: Task) {
        when (current) {
            Task.Idle -> state.update { it.copy(connection = ConnectionStatus.Disconnected) }
            is Task.Pairing -> pairing.pair(current)
            is Task.KeepSession -> {
                sessions.keep(current.pairing)
                // keep returns only when the computer no longer knows this device.
                task.compareAndSet(current, Task.Idle)
            }
        }
    }
}
