package com.swayconnect.android.ui

import com.swayconnect.android.data.StoredPairing
import com.swayconnect.android.ui.state.ConnectionStatus
import com.swayconnect.android.ui.state.KeepAwakeStatus
import com.swayconnect.android.ui.state.keepAwake
import com.swayconnect.protocol.Proofs
import com.swayconnect.protocol.RejectCode
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The session of the stored pairing: stop, refusals, revoke, reconnects (docs/PROTOCOL.md 13). */
internal class SessionLifecycleTest : ViewModelFlowTest() {
    @Test(timeout = TIMEOUT_MS)
    fun `a stop closes the session while its read still blocks`() = runBlocking {
        store.save(StoredPairing(profile, ByteArray(Proofs.KEY_BYTES) { 1 }))
        val transport = PipeTransport(fingerprint)
        val model = modelWith(transport)
        val startedActivity = launch(Dispatchers.Default) { model.connection.connectWhileStarted() }
        // No frame is ever sent: the session blocks in the read of `hello`.
        assertTrue("the connection opened", transport.opened.await(TIMEOUT_MS, TimeUnit.MILLISECONDS))

        startedActivity.cancelAndJoin()

        assertTrue("the connection is closed", transport.closed.await(CLOSE_WAIT_MS, TimeUnit.MILLISECONDS))
    }

    /** docs/PROTOCOL.md 6.4 and docs/DESIGN.md 8.4. */

    @Test(timeout = TIMEOUT_MS)
    fun `auth_failed forgets the stored pairing and is not sent again`() = runBlocking {
        store.save(StoredPairing(profile, ByteArray(Proofs.KEY_BYTES) { 1 }))
        val transport = RejectingTransport(fingerprint, RejectCode.AUTH_FAILED)
        val model = modelWith(transport)
        val startedActivity = launch(Dispatchers.Default) { model.connection.connectWhileStarted() }

        val unpaired = withTimeout(TIMEOUT_MS) { model.state.first { it.unpaired } }

        assertNull(unpaired.server)
        assertNull("the profile and the key are gone", store.load())
        assertEquals(1, transport.opens.get())
        startedActivity.cancelAndJoin()
    }

    /** docs/PROTOCOL.md 5.2 and 13.2 rule 5: the same `auth` would be refused again. */

    @Test(timeout = TIMEOUT_MS)
    fun `a reject other than auth_failed keeps the pairing and is not retried`() = runBlocking {
        store.save(StoredPairing(profile, ByteArray(Proofs.KEY_BYTES) { 1 }))
        val transport = RejectingTransport(fingerprint, RejectCode.UNSUPPORTED_VERSION)
        val model = modelWith(transport)
        val startedActivity = launch(Dispatchers.Default) { model.connection.connectWhileStarted() }

        val refused = withTimeout(TIMEOUT_MS) {
            model.state.first { it.connectionProblem != null && it.connection == ConnectionStatus.Disconnected }
        }

        assertEquals(false, refused.unpaired)
        assertNotNull("the pairing stays", store.load())
        assertEquals(1, transport.opens.get())
        startedActivity.cancelAndJoin()
    }

    /** The reviewed target must be the target used: the dialog was opened for the link of that moment. */
    /** docs/UX.md 16 "Wrong fingerprint": a possible impersonation is not an outage, so it is not retried. */

    @Test(timeout = TIMEOUT_MS)
    fun `another computer certificate stops the session without a retry`() = runBlocking {
        store.save(StoredPairing(profile, key))
        val transport = WrongCertificateTransport()
        val model = modelWith(transport)
        startedActivities.launch { model.connection.connectWhileStarted() }

        val wrong = withTimeout(TIMEOUT_MS) { model.state.first { it.wrongKey } }
        delay(RECONNECT_WAIT_MS * 3)

        assertEquals(ConnectionStatus.Disconnected, wrong.connection)
        assertEquals("one attempt, no backoff loop", 1, transport.opens.get())
        assertNotNull("the pairing stays", store.load())
    }

    @Test(timeout = TIMEOUT_MS)
    fun `bye with revoked forgets the stored pairing`() = runBlocking {
        val (model, transport) = readySession()

        transport.send("""{"type":"bye","code":"revoked","message":"from the test"}""")

        val unpaired = withTimeout(TIMEOUT_MS) { model.state.first { it.unpaired } }
        assertNull(unpaired.server)
        assertNull("the profile and the key are gone", store.load())
    }

    @Test(timeout = TIMEOUT_MS)
    fun `retry now ends the wait between two attempts`() = runBlocking {
        store.save(StoredPairing(profile, key))
        val transport = UnreachableTransport()
        val model = modelWith(transport)
        startedActivities.launch { model.connection.connectWhileStarted() }
        // After the third failure the app waits 4 s for the next attempt.
        repeat(3) { assertTrue("attempt ${it + 1}", transport.attempts.tryAcquire(TIMEOUT_MS, TimeUnit.MILLISECONDS)) }
        withTimeout(TIMEOUT_MS) { model.state.first { it.connection == ConnectionStatus.Backoff } }

        model.connection.retryNow()

        assertTrue("an attempt follows at once", transport.attempts.tryAcquire(RETRY_WAIT_MS, TimeUnit.MILLISECONDS))
    }

    @Test(timeout = TIMEOUT_MS)
    fun `bye scopes_changed reconnects at once`() = runBlocking {
        val transport = PipeTransport(fingerprint)
        val (model, _) = readySession(transport = transport)

        transport.send("""{"type":"bye","code":"scopes_changed","message":"from the test"}""")

        // The backoff would wait 1 s before the next attempt.
        assertTrue("a new connection follows at once", transport.laterOpens.tryAcquire(RECONNECT_WAIT_MS, TimeUnit.MILLISECONDS))
        assertEquals(false, model.state.value.unpaired)
    }

    @Test(timeout = TIMEOUT_MS)
    fun `the session state stays as not live when the connection ends`() = runBlocking {
        val (model, transport) = readySession(session = SESSION_AWAKE)
        withTimeout(TIMEOUT_MS) { model.state.first { it.session != null } }

        transport.toClient.close()

        val stale = withTimeout(TIMEOUT_MS) { model.state.first { it.session?.live == false } }
        assertTrue(stale.keepAwake is KeepAwakeStatus.On)
    }

    /** docs/UX.md 10.3: `{already_locked: true}` shows one line. */
}
