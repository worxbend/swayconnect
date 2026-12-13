package com.swayconnect.android.ui

import com.swayconnect.android.data.StoredPairing
import com.swayconnect.android.ui.state.Area
import com.swayconnect.android.ui.state.PairPhase
import com.swayconnect.android.ui.state.Screen
import com.swayconnect.protocol.FrameCodec
import com.swayconnect.protocol.Limits
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pairing: the form, the attempt and its end (docs/UX.md 11). */
internal class PairingFlowTest : ViewModelFlowTest() {
    @Test(timeout = TIMEOUT_MS)
    fun `cancel gives the form back while the connect still blocks`() {
        val transport = BlockedTransport()
        val model = modelWith(transport)
        model.beginPairingWithLink()
        assertTrue("the connect began", transport.entered.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))
        assertEquals(PairPhase.Connecting, model.state.value.pair.phase)

        model.pairing.cancelPairing()

        // Read at once, with no wait: the connect has not returned.
        assertEquals(PairPhase.Editing, model.state.value.pair.phase)
        assertEquals("the link is dropped with the attempt", "", model.state.value.pair.link)
        transport.release.countDown()
    }

    @Test(timeout = TIMEOUT_MS)
    fun `a pairing attempt needs no started activity and outlives a stop`() = runBlocking {
        val transport = PipeTransport(fingerprint)
        val model = modelWith(transport)
        model.beginPairingWithLink()
        assertTrue("the connection opened", transport.opened.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))

        // Undispatched: the activity counts as started before the next line stops it.
        val startedActivity = launch(start = CoroutineStart.UNDISPATCHED) { model.connection.connectWhileStarted() }
        startedActivity.cancelAndJoin()

        // The attempt goes on: it answers a hello that comes after the stop.
        FrameCodec.write(transport.toClient, hello(), Limits.MAX_FRAME_S2C_UNTIL_WELCOME)
        val answer = FrameCodec.read(transport.fromClient, Limits.MAX_FRAME_C2S_BEFORE_WELCOME)
        assertEquals("pair", answer?.getValue("type")?.jsonPrimitive?.content)
    }

    /** docs/DESIGN.md 8.4: background means disconnect. Found on a device: the blocked read kept the stop from arriving. */

    @Test(timeout = TIMEOUT_MS)
    fun `a link that arrives while the replace dialog is open closes the dialog`() = runBlocking {
        store.save(StoredPairing(profile, key))
        val model = modelWith(BlockedTransport())
        withTimeout(TIMEOUT_MS) { model.state.first { it.server != null } }
        model.beginPairingWithLink()
        assertTrue("the dialog is open", model.state.value.pair.confirmingReplace)

        model.pairing.onPairingLink(link.replace("192.0.2.1", "192.0.2.2"))

        val form = model.state.value.pair
        assertEquals(false, form.confirmingReplace)
        assertEquals("192.0.2.2", form.target?.host)
    }

    /** UX 11 step 4: after `pairing.confirmed` the pair screen stays for "What this phone can do" until Done. */

    @Test(timeout = TIMEOUT_MS)
    fun `a confirmed pairing shows what the phone can do until done`() = runBlocking {
        val transport = PipeTransport(fingerprint)
        val model = modelWith(transport)
        withTimeout(TIMEOUT_MS) { model.state.first { it.screen == Screen.Pair } }
        model.shell.selectArea(Area.More)
        model.beginPairingWithLink()

        transport.servePairing(ByteArray(SECRET_BYTES) { 9 })

        val confirmed = withTimeout(TIMEOUT_MS) { model.state.first { it.pair.phase == PairPhase.Confirmed } }
        assertEquals(Screen.Pair, confirmed.screen)
        assertEquals("desk", confirmed.server?.name)
        assertNull("scopes come from the next welcome only", confirmed.granted)
        assertNotNull("the pairing is stored", store.load())

        model.pairing.finishPairing()

        assertEquals(Screen.Desktop, model.state.value.screen)
        assertEquals("Done goes to the Desktop area", Area.Desktop, model.state.value.area)
        assertEquals(PairPhase.Editing, model.state.value.pair.phase)
    }
}
