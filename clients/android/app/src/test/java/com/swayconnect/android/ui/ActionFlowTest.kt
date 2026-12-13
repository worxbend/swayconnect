package com.swayconnect.android.ui

import com.swayconnect.android.ui.state.Sheet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Actions: spinners, refusals, More and close (docs/PROTOCOL.md section 11, docs/UX.md 10 and 16). */
internal class ActionFlowTest : ViewModelFlowTest() {
    @Test(timeout = TIMEOUT_MS)
    fun `a refusal reads as a plain sentence and forbidden opens the Locked sheet`() = runBlocking {
        val (model, transport) = readySession()
        model.windows.focusWindow(7)
        val first = transport.readClientFrame()
        transport.send("""{"type":"res","id":${first.getValue("id")},"ok":false,"error":{"code":"not_found","message":"x"}}""")
        val gone = withTimeout(TIMEOUT_MS) { model.state.first { it.notice != null } }
        assertEquals("That window is gone.", gone.notice)

        model.windows.focusWindow(8)
        val second = transport.readClientFrame()
        val forbidden = """{"code":"forbidden","message":"x","detail":{"scope":"control"}}"""
        transport.send("""{"type":"res","id":${second.getValue("id")},"ok":false,"error":$forbidden}""")
        val locked = withTimeout(TIMEOUT_MS) { model.state.first { it.sheet != null } }
        assertEquals(Sheet.Locked("control"), locked.sheet)
    }

    @Test(timeout = TIMEOUT_MS)
    fun `a second tap on a target that still waits sends no second request`() = runBlocking {
        val (model, transport) = readySession()

        model.windows.focusWindow(7)
        model.windows.focusWindow(7)
        assertEquals(7L, transport.readClientFrame().windowId())
        model.windows.focusWindow(8)

        // A second request for window 7 would be on the wire before this one.
        assertEquals(8L, transport.readClientFrame().windowId())
    }

    @Test(timeout = TIMEOUT_MS)
    fun `an answer ends only the spinner of its own action`() = runBlocking {
        val (model, transport) = readySession()
        model.windows.focusWindow(7)
        val first = transport.readClientFrame()
        model.windows.focusWindow(8)
        transport.readClientFrame()

        transport.send("""{"type":"res","id":${first.getValue("id")},"ok":false,"error":{"code":"not_found","message":"from the test"}}""")

        val refused = withTimeout(TIMEOUT_MS) { model.state.first { it.notice != null } }
        assertEquals(8L, refused.pendingTargetId)
    }

    /** docs/PROTOCOL.md 6.4, the path through `bye`. */

    @Test(timeout = TIMEOUT_MS)
    fun `lock says already locked`() = runBlocking {
        val (model, transport) = readySession(ops = """["ping","state.subscribe","session.lock"]""", session = SESSION_AWAKE)

        model.more.lockComputer()
        val request = transport.readClientFrame()
        assertEquals("session.lock", request.op())
        transport.send("""{"type":"res","id":${request.getValue("id")},"ok":true,"result":{"already_locked":true}}""")

        val locked = withTimeout(TIMEOUT_MS) { model.state.first { it.notice != null } }
        assertEquals("Already locked.", locked.notice)
    }

    @Test(timeout = TIMEOUT_MS)
    fun `keep awake sends the chosen duration`() = runBlocking {
        val (model, transport) = readySession(ops = """["ping","state.subscribe","keep_awake.set"]""", session = SESSION_AWAKE)

        model.more.keepAwakeOn(durationS = 3_600)

        val request = transport.readClientFrame()
        assertEquals("keep_awake.set", request.op())
        val args = request.getValue("args").jsonObject
        assertEquals(true, args.getValue("enabled").jsonPrimitive.boolean)
        assertEquals(3_600L, args.getValue("duration_s").jsonPrimitive.long)
    }

    /** docs/PROTOCOL.md 17.7 and 17.19 item 18: `window.close` only after the user's yes. */

    @Test(timeout = TIMEOUT_MS)
    fun `close sends only from an open confirm sheet`() = runBlocking {
        val (model, transport) = readySession(ops = """["ping","state.subscribe","window.focus","window.close"]""")

        model.windows.askToCloseWindow(101)
        model.shell.closeSheet()
        model.windows.confirmClose()
        assertNextFrameIsMarker(model, transport, 102)

        model.windows.askToCloseWindow(103)
        model.windows.confirmClose()
        val close = transport.readClientFrame()
        assertEquals("window.close", close.op())
        assertEquals(103L, close.windowId())
        assertNull(model.state.value.sheet)
    }
}
