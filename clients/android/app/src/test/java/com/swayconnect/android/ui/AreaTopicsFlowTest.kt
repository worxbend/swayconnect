package com.swayconnect.android.ui

import com.swayconnect.android.ui.state.Area
import com.swayconnect.android.ui.state.Countdown
import com.swayconnect.android.ui.state.KeepAwakeStatus
import com.swayconnect.android.ui.state.KeysRefusal
import com.swayconnect.android.ui.state.PendingControl
import com.swayconnect.android.ui.state.Typed
import com.swayconnect.android.ui.state.keepAwake
import com.swayconnect.protocol.Holder
import com.swayconnect.protocol.InputTarget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The optional topics and the Audio, Launch and Keys areas (docs/PROTOCOL.md 17.1). */
internal class AreaTopicsFlowTest : ViewModelFlowTest() {
    @Test(timeout = TIMEOUT_MS)
    fun `the session topic is subscribed when offered and its keep-awake counts down`() = runBlocking {
        val (model, transport) = readySession(session = SESSION_AWAKE)

        assertEquals(listOf("desktop", "session"), transport.subscribedTopics())
        val awake = withTimeout(TIMEOUT_MS) { model.state.first { it.keepAwake != null } }
        val status = awake.keepAwake as KeepAwakeStatus.On
        assertEquals(Holder.THIS_DEVICE, status.holder)
        assertTrue("counted from remaining_ms", checkNotNull(status.leftMs) in 1..AWAKE_LEFT_MS)
        assertEquals(Countdown.Minutes(52), Countdown.of(status.leftMs))
    }

    @Test(timeout = TIMEOUT_MS)
    fun `a server without the session topic gets a desktop subscription only`() = runBlocking {
        val (model, transport) = readySession()

        assertEquals(listOf("desktop"), transport.subscribedTopics())
        assertNull(model.state.value.session)
    }

    @Test(timeout = TIMEOUT_MS)
    fun `audio, media and apps are subscribed when offered and their states shown`() = runBlocking {
        val (model, transport) = readySession(session = SESSION_AWAKE, topics = mapOf("audio" to AUDIO, "media" to MEDIA, "apps" to APPS))

        assertEquals(listOf("desktop", "session", "audio", "media", "apps"), transport.subscribedTopics())
        val shown = withTimeout(TIMEOUT_MS) { model.state.first { it.audio != null && it.media != null && it.apps != null } }
        assertEquals(40, shown.audio?.let { it.shownVolume(it.state.sinks.single()) })
        assertEquals(3L, shown.media?.activePlayer?.id)
        assertEquals(listOf("firefox"), shown.apps?.state?.apps?.map { it.entryId })
    }

    /** docs/UX.md 7.2: at most 10 values a second while dragging, and always the final value. */

    @Test(timeout = TIMEOUT_MS)
    fun `a volume drag sends few values and the final one last`() = runBlocking {
        val (model, transport) = readySession(ops = """["ping","state.subscribe","audio.set_volume"]""", topics = mapOf("audio" to AUDIO))
        withTimeout(TIMEOUT_MS) { model.state.first { it.audio != null } }

        for (pct in 41..90) model.audio.dragVolume(1, pct)
        model.audio.finishVolume(1, 140)
        val sent = mutableListOf<Long>()
        while (sent.lastOrNull() != 100L) {
            val request = transport.readClientFrame()
            assertEquals("audio.set_volume", request.op())
            sent += request.getValue("args").jsonObject.getValue("volume_pct").jsonPrimitive.long
            transport.send("""{"type":"res","id":${request.getValue("id")},"ok":true,"result":{}}""")
        }

        assertTrue("throttled, not one request per value: $sent", sent.size <= 5)
        assertEquals("cut to max_volume_pct", 100L, sent.last())
        assertEquals(100, model.state.value.audio?.let { it.shownVolume(it.state.sinks.single()) })
    }

    /** docs/UX.md 8.2: after `ok` the app shows Desktop on the target page with the ghost tile, until a new window. */

    @Test(timeout = TIMEOUT_MS)
    fun `a launch returns to Desktop with the ghost tile until a new window appears there`() = runBlocking {
        val (model, transport) =
            readySession(
                ops = """["ping","state.subscribe","app.launch"]""",
                workspaces = workspaces(focused = 1, 1, 2),
                transport = PipeTransport(fingerprint, windows = window(101, workspace = 2)),
                topics = mapOf("apps" to APPS),
            )
        withTimeout(TIMEOUT_MS) { model.state.first { it.apps != null } }
        model.shell.selectArea(Area.Launch)

        model.launcher.launchApp("firefox", number = 2)
        val request = transport.readClientFrame()
        assertEquals("app.launch", request.op())
        assertEquals(2L, request.getValue("args").jsonObject.getValue("number").jsonPrimitive.long)
        transport.send("""{"type":"res","id":${request.getValue("id")},"ok":true,"result":{}}""")

        val ghost = withTimeout(TIMEOUT_MS) { model.state.first { it.pendingLaunch != null } }
        assertEquals(Area.Desktop, ghost.area)
        assertEquals(2L, ghost.selectedWorkspaceId)
        assertEquals(setOf(101L), ghost.pendingLaunch?.knownWindowIds)

        transport.send(
            """{"type":"evt","event":"state.changed","data":{"topic":"desktop","rev":2,"data":{"sway":{"online":true,"version":null},""" +
                """"workspaces":${workspaces(focused = 2, 1, 2)},"windows":[${window(101, 2).trim('[', ']')},${window(102, 2).trim('[', ']')}],"truncated":false}}}"""
        )
        val opened = withTimeout(TIMEOUT_MS) { model.state.first { it.desktop?.windows?.size == 2 } }
        assertNull(opened.pendingLaunch)
    }

    /** docs/UX.md 9.2 and 17.19 item 19: parts in order, stop at the first error, no Return after a refusal. */

    @Test(timeout = TIMEOUT_MS)
    fun `typing stops at the first refusal and records what arrived`() = runBlocking {
        val (model, transport) =
            readySession(
                ops = """["ping","state.subscribe","window.focus","input.text","input.key"]""",
                workspaces = workspaces(focused = 1, 1),
                transport = PipeTransport(fingerprint, windows = window(101, workspace = 1, focused = true)),
            )
        model.shell.selectArea(Area.Keys)
        assertEquals(InputTarget.Window(101), model.state.value.keys?.target)

        model.typing.sendText(listOf("abc", "dé", "fgh"), thenReturn = true)
        val first = transport.readClientFrame()
        assertEquals("input.text", first.op())
        assertEquals(101L, first.windowId())
        transport.send("""{"type":"res","id":${first.getValue("id")},"ok":true,"result":{"delivered_chars":3}}""")
        val second = transport.readClientFrame()
        assertEquals("dé", second.getValue("args").jsonObject.getValue("text").jsonPrimitive.content)
        transport.send(
            """{"type":"res","id":${second.getValue("id")},"ok":false,"error":{"code":"focus_changed","message":"moved",""" +
                """"detail":{"delivered_chars":1,"focused_window_id":102}}}"""
        )

        val stopped = withTimeout(TIMEOUT_MS) { model.state.first { it.keys?.refusal != null } }
        assertEquals(Typed(1, 4, 8), stopped.keys?.typed)
        assertEquals(KeysRefusal.FocusChanged(102), stopped.keys?.refusal)
        withTimeout(TIMEOUT_MS) { model.state.first { it.pendingControl == null } }
        assertNextFrameIsMarker(model, transport, 103)
    }

    /** A long paste outlasts the `input_text` burst (17.14): a rate-limited part waits the hint once, then goes again. */

    @Test(timeout = TIMEOUT_MS)
    fun `a rate-limited part waits the server hint and is sent again`() = runBlocking {
        val (model, transport) =
            readySession(
                ops = """["ping","state.subscribe","window.focus","input.text","input.key"]""",
                workspaces = workspaces(focused = 1, 1),
                transport = PipeTransport(fingerprint, windows = window(101, workspace = 1, focused = true)),
            )
        model.shell.selectArea(Area.Keys)

        val parts = listOf("a", "b", "c", "d", "e")
        model.typing.sendText(parts, thenReturn = false)
        for (part in parts.take(4)) {
            val request = transport.readClientFrame()
            assertEquals(part, request.getValue("args").jsonObject.getValue("text").jsonPrimitive.content)
            transport.send("""{"type":"res","id":${request.getValue("id")},"ok":true,"result":{"delivered_chars":1}}""")
        }
        val limited = transport.readClientFrame()
        assertEquals("e", limited.getValue("args").jsonObject.getValue("text").jsonPrimitive.content)
        transport.send(
            """{"type":"res","id":${limited.getValue("id")},"ok":false,"error":{"code":"rate_limited","message":"slow down",""" +
                """"detail":{"class":"input_text","retry_after_ms":50}}}"""
        )
        assertEquals("the Typing spinner stays during the wait", PendingControl.Typing, model.state.value.pendingControl)
        val again = transport.readClientFrame()
        assertEquals("input.text", again.op())
        assertEquals("e", again.getValue("args").jsonObject.getValue("text").jsonPrimitive.content)
        transport.send("""{"type":"res","id":${again.getValue("id")},"ok":true,"result":{"delivered_chars":1}}""")

        val done = withTimeout(TIMEOUT_MS) { model.state.first { it.pendingControl == null && it.keys?.typed != null } }
        assertEquals(Typed(1, 5, 5), done.keys?.typed)
        assertNull(done.keys?.refusal)
        assertNull(done.notice)
    }

    /** docs/UX.md 8.2: the holder of the launcher who may type goes to Keys with the launcher as target. */

    @Test(timeout = TIMEOUT_MS)
    fun `opening the launcher as its holder opens Keys on the launcher`() = runBlocking {
        val (model, transport) = readySession(ops = """["ping","state.subscribe","launcher.open","input.text"]""")
        model.shell.selectArea(Area.Launch)

        model.launcher.openComputerLauncher()
        val request = transport.readClientFrame()
        assertEquals("launcher.open", request.op())
        transport.send("""{"type":"res","id":${request.getValue("id")},"ok":true,"result":{"already_open":false}}""")

        val keys = withTimeout(TIMEOUT_MS) { model.state.first { it.area == Area.Keys } }
        assertEquals(InputTarget.Launcher, keys.keys?.target)
    }

    @Test(timeout = TIMEOUT_MS)
    fun `a launcher another device holds says it is open`() = runBlocking {
        val (model, transport) = readySession(ops = """["ping","state.subscribe","launcher.open","input.text"]""")

        model.launcher.openComputerLauncher()
        val request = transport.readClientFrame()
        transport.send("""{"type":"res","id":${request.getValue("id")},"ok":true,"result":{"already_open":true}}""")

        val notice = withTimeout(TIMEOUT_MS) { model.state.first { it.notice != null } }
        assertEquals("Fuzzel is open on the computer.", notice.notice)
        assertEquals(Area.Desktop, notice.area)
    }
}
