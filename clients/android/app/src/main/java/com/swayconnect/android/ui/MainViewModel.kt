package com.swayconnect.android.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.swayconnect.android.AppContainer
import com.swayconnect.android.ui.audio.AudioMediaController
import com.swayconnect.android.ui.connection.ConnectionSupervisor
import com.swayconnect.android.ui.connection.DesktopSnapshots
import com.swayconnect.android.ui.connection.PairingRepository
import com.swayconnect.android.ui.connection.SessionKeeper
import com.swayconnect.android.ui.connection.SessionPresenter
import com.swayconnect.android.ui.connection.StateFollower
import com.swayconnect.android.ui.connection.Task
import com.swayconnect.android.ui.desktop.DesktopNavigator
import com.swayconnect.android.ui.desktop.WindowController
import com.swayconnect.android.ui.keys.TypingController
import com.swayconnect.android.ui.launch.LaunchController
import com.swayconnect.android.ui.more.MoreController
import com.swayconnect.android.ui.more.PreferencesController
import com.swayconnect.android.ui.pair.PairingCoordinator
import com.swayconnect.android.ui.shell.ShellNavigator
import com.swayconnect.android.ui.state.ConnectionStatus
import com.swayconnect.android.ui.state.PairForm
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.protocol.SwayConnectClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * The one view model of the app. It builds the parts that own the single connection and the screen areas, and
 * starts their loops; the UI renders [state] only and calls the part of the area it shows.
 */
class MainViewModel(private val container: AppContainer) : ViewModel() {
    private val mutableState = MutableStateFlow(UiState(pair = PairForm(deviceName = container.defaultDeviceName)))

    val state: StateFlow<UiState> = mutableState.asStateFlow()

    /** For `LocalIconCache` (slice A2 provides it around the shell). */
    val iconCache get() = container.iconCache

    private val background = Background(viewModelScope, container.io)

    private val actions = ActionRunner(mutableState, background)

    /** Screen, area, sheet and Back. */
    internal val shell = ShellNavigator(mutableState)

    /** The desktop pager and Drive mode. */
    internal val navigator = DesktopNavigator(mutableState, actions, background)

    /** The window actions of the desktop. */
    internal val windows = WindowController(mutableState, actions)

    /** The Audio area. */
    internal val audio = AudioMediaController(mutableState, actions)

    /** The Launch area. */
    internal val launcher = LaunchController(mutableState, actions, background)

    /** The Keys area. */
    internal val typing = TypingController(mutableState, actions)

    /** Keep awake and lock. */
    internal val more = MoreController(mutableState, actions)

    /** Local phone preferences (theme, haptics, reduce motion). */
    internal val preferences = PreferencesController(container.settingsStore)

    private val task = MutableStateFlow<Task>(Task.Idle)

    private val snapshots = DesktopSnapshots(container.desktopCache)

    private val pairings = PairingRepository(mutableState, container.profileStore, snapshots, container.defaultDeviceName)

    private val client =
        SwayConnectClient(
            container.transport,
            container.io,
            container.clientInfo,
            onOpened = { mutableState.update { it.copy(connection = ConnectionStatus.Authenticating) } },
        )

    private val follower = StateFollower(mutableState, navigator, snapshots)

    private val sessions =
        SessionKeeper(mutableState, client, pairings, SessionPresenter(mutableState, listOf(actions, navigator), follower, container.iconCache))

    /** The pair form, the pairing attempt and forgetting the pairing. */
    internal val pairing = PairingCoordinator(mutableState, task, client, pairings, background)

    /** The connection loop: the activity's lifetime and the retry button. */
    internal val connection = ConnectionSupervisor(mutableState, task, pairing, sessions)

    init {
        background.launch { pairing.loadStored() }
        background.launch { connection.run() }
        background.launch { snapshots.run() }
        background.launch { follower.runCountdown() }
        background.launch { audio.sendVolumes() }
        container.iconCache?.let { cache -> background.launch { cache.run() } }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(MainViewModel::class.java)) { "unknown view model ${modelClass.name}" }
            return MainViewModel(container) as T
        }
    }
}

internal fun monotonicMs(): Long = System.nanoTime() / 1_000_000
