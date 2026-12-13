package com.swayconnect.android.ui.audio

import com.swayconnect.android.ui.ActionRunner
import com.swayconnect.android.ui.state.LatestValueSender
import com.swayconnect.android.ui.state.PendingControl
import com.swayconnect.android.ui.state.Refusal
import com.swayconnect.android.ui.state.UiState
import com.swayconnect.android.ui.state.withNowPlayingHidden
import com.swayconnect.android.ui.state.withVolumeAnswered
import com.swayconnect.android.ui.state.withVolumeDragged
import com.swayconnect.android.ui.state.withVolumeFailed
import com.swayconnect.android.ui.state.withVolumeReleased
import com.swayconnect.protocol.MediaCommand
import com.swayconnect.protocol.Op
import com.swayconnect.protocol.RequestFailedException
import com.swayconnect.protocol.controlMedia
import com.swayconnect.protocol.setDefaultDevice
import com.swayconnect.protocol.setMuted
import com.swayconnect.protocol.setVolume
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet

/** The Audio area: volume, mute, default devices and media players (docs/UX.md 7). */
internal class AudioMediaController(private val state: MutableStateFlow<UiState>, private val actions: ActionRunner) {
    /** The volume sliders' throttle (docs/UX.md 7.2): device id to volume. */
    private val volumeSender = LatestValueSender<Long, Int>(VOLUME_INTERVAL_MS, ::sendVolume)

    /** Sends the throttled volumes until the scope ends. */
    suspend fun sendVolumes() = volumeSender.run()

    /**
     * The finger moved the slider of [deviceId] to [pct]. The slider shows its own value; at most 10 values a second
     * go out (docs/UX.md 7.2).
     */
    fun dragVolume(deviceId: Long, pct: Int) {
        if (!actions.canCall(Op.AUDIO_SET_VOLUME)) return
        val draft = state.updateAndGet { it.withVolumeDragged(deviceId, pct) }.audio?.drafts?.get(deviceId) ?: return
        volumeSender.offer(deviceId, draft.pct)
    }

    /** `onValueChangeFinished` at [pct]: this value is always sent, and the slider keeps it until the next state. */
    fun finishVolume(deviceId: Long, pct: Int) {
        if (!actions.canCall(Op.AUDIO_SET_VOLUME)) return
        val draft = state.updateAndGet { it.withVolumeReleased(deviceId, pct) }.audio?.drafts?.get(deviceId) ?: return
        volumeSender.offer(deviceId, draft.pct)
    }

    /** A phone volume key while Audio is shown: the default output moves by [deltaPct] (docs/UX.md 7.2). */
    fun stepDefaultVolume(deltaPct: Int) {
        val audio = state.value.audio ?: return
        val sink = audio.defaultSink ?: return
        finishVolume(sink.id, audio.shownVolume(sink) + deltaPct)
    }

    /** Unmuting a source needs `audio.capture`; the server enforces it and the UI shows the lock. */
    fun setMuted(deviceId: Long, muted: Boolean) {
        actions.actOn(PendingControl.Device(deviceId), Op.AUDIO_SET_MUTE) { it.setMuted(deviceId, muted) }
    }

    fun setDefaultDevice(deviceId: Long) {
        actions.actOn(PendingControl.Device(deviceId), Op.AUDIO_SET_DEFAULT) { it.setDefaultDevice(deviceId) }
    }

    fun controlMedia(playerId: Long, command: MediaCommand) {
        actions.actOn(PendingControl.Player(playerId), command.op) { it.controlMedia(playerId, command) }
    }

    /** "Hide until next track" on the now-playing capsule (docs/UX.md 4.3). */
    fun hideNowPlaying() {
        state.update { it.withNowPlayingHidden() }
    }

    /** One send of the throttle. It never throws: a refusal shows its line, and a failed final value shows the server's. */
    private suspend fun sendVolume(deviceId: Long, pct: Int) {
        val session = actions.session
        if (session == null) {
            state.update { it.withVolumeFailed(deviceId, pct) }
            return
        }
        val failure: IOException? =
            try {
                session.setVolume(deviceId, pct)
                null
            } catch (e: IOException) {
                e
            }
        state.update {
            when (failure) {
                null -> it.withVolumeAnswered(deviceId, pct)
                is RequestFailedException -> actions.refusal(it, failure).withVolumeFailed(deviceId, pct)
                else -> it.copy(notice = Refusal.NO_ANSWER).withVolumeFailed(deviceId, pct)
            }
        }
    }

    private companion object {
        const val VOLUME_INTERVAL_MS = 100L
    }
}
