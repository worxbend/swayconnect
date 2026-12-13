package com.swayconnect.android.ui

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The desktop pager: Drive, follow-focus and the desktop cache (docs/UX.md 5.5, 17.9). */
internal class DesktopFlowTest : ViewModelFlowTest() {
    @Test(timeout = TIMEOUT_MS)
    fun `drive sends one request after a user fling`() = runBlocking {
        val (model, transport) = drivingSession()

        model.navigator.onUserDrag()
        model.navigator.onPageSettled(3)

        val frame = transport.readClientFrame()
        assertEquals("workspace.focus", frame.op())
        assertEquals(3L, frame.getValue("args").jsonObject.getValue("workspace_id").jsonPrimitive.long)
        delay(HOLD_WAIT_MS)
        assertNextFrameIsMarker(model, transport, 101)
    }

    @Test(timeout = TIMEOUT_MS)
    fun `drive sends nothing when the settled workspace is the focused one`() = runBlocking {
        val (model, transport) = drivingSession()

        model.navigator.onUserDrag()
        model.navigator.onPageSettled(1)
        delay(HOLD_WAIT_MS)

        assertNextFrameIsMarker(model, transport, 101)
    }

    /** docs/UX.md 5.5 rule 4: while "Drive paused" shows, a swipe only browses. */

    @Test(timeout = TIMEOUT_MS)
    fun `drive paused by a rate limit sends nothing on the next swipe`() = runBlocking {
        val (model, transport) = drivingSession()
        model.navigator.onUserDrag()
        model.navigator.onPageSettled(3)
        val first = transport.readClientFrame()
        transport.send("""{"type":"res","id":${first.getValue("id")},"ok":false,"error":{"code":"rate_limited","message":"x"}}""")
        withTimeout(TIMEOUT_MS) { model.state.first { it.drivePaused } }

        model.navigator.onUserDrag()
        model.navigator.onPageSettled(2)
        delay(HOLD_WAIT_MS)

        assertNextFrameIsMarker(model, transport, 101)
    }

    @Test(timeout = TIMEOUT_MS)
    fun `a follow-focus scroll sends nothing`() = runBlocking {
        val (model, transport) = drivingSession()

        transport.sendDesktop(rev = 2, workspaces(focused = 2, 1, 2, 3))
        val followed = withTimeout(TIMEOUT_MS) { model.state.first { it.selectedWorkspaceId == 2L } }
        assertNull("the guard let the pager follow", followed.followFocusChip)
        // The pager scrolls there by itself and reports the settle.
        model.navigator.onPageSettled(2)
        delay(HOLD_WAIT_MS)

        assertNextFrameIsMarker(model, transport, 101)
    }

    @Test(timeout = TIMEOUT_MS)
    fun `a workspace removed before the current page sends nothing`() = runBlocking {
        val (model, transport) = drivingSession()
        model.navigator.onPageSettled(3)

        transport.sendDesktop(rev = 2, workspaces(focused = 1, 1, 3))
        val resynced = withTimeout(TIMEOUT_MS) { model.state.first { it.desktop?.workspaces?.size == 2 } }
        assertEquals(3L, resynced.selectedWorkspaceId)
        // The pager jumps from index 2 to index 1 to keep workspace 3, and reports that settle.
        model.navigator.onPageSettled(3)
        delay(HOLD_WAIT_MS)

        assertNextFrameIsMarker(model, transport, 101)
    }

    @Test(timeout = TIMEOUT_MS)
    fun `a touched pager shows the moved chip instead of following`() = runBlocking {
        val (model, transport) = drivingSession()
        model.navigator.onPagerTouch(down = true)
        model.navigator.onPagerTouch(down = false)

        transport.sendDesktop(rev = 2, workspaces(focused = 2, 1, 2, 3))

        val moved = withTimeout(TIMEOUT_MS) { model.state.first { it.followFocusChip != null } }
        assertEquals(2L, moved.followFocusChip)
        assertEquals(1L, moved.selectedWorkspaceId)
    }

    /** docs/PROTOCOL.md 17.15 and 17.19 item 20. */

    @Test(timeout = TIMEOUT_MS)
    fun `the live state is cached without titles when state titles is missing`() = runBlocking {
        val window = """{"id":101,"workspace_id":1,"app_id":"foot","title":"secret","focused":true,"urgent":false,"floating":false,"fullscreen":false}"""
        val (model, _) = readySession(workspaces = workspaces(focused = 1, 1), transport = PipeTransport(fingerprint, windows = "[$window]"))

        val cached = withTimeout(TIMEOUT_MS) {
            while (desktopCache.load(profile.fp) == null) delay(POLL_MS)
            checkNotNull(desktopCache.load(profile.fp))
        }

        assertEquals(listOf<String?>(null), cached.desktop.windows.map { it.title })
        assertEquals(model.state.value.lastSeenAtMs, cached.savedAtMs)
    }

    @Test(timeout = TIMEOUT_MS)
    fun `a cached snapshot shows dimmed before the first connection`() = runBlocking {
        val window = """{"id":101,"workspace_id":1,"app_id":"foot","title":null,"focused":true,"urgent":false,"floating":false,"fullscreen":false}"""
        val seed = PipeTransport(fingerprint, windows = "[$window]")
        readySession(workspaces = workspaces(focused = 1, 1), transport = seed)
        withTimeout(TIMEOUT_MS) { while (desktopCache.load(profile.fp) == null) delay(POLL_MS) }

        // A second start of the app, with a computer that does not answer.
        val model = modelWith(BlockedTransport())

        val shown = withTimeout(TIMEOUT_MS) { model.state.first { it.desktop != null } }
        assertEquals(false, shown.desktopLive)
        assertEquals(listOf(101L), shown.desktop?.windows?.map { it.id })
    }
}
