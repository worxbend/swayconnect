package com.swayconnect.android.ui

import androidx.lifecycle.viewModelScope
import com.swayconnect.android.AppContainer
import com.swayconnect.android.data.DesktopCache
import com.swayconnect.android.data.MemorySecretsStore
import com.swayconnect.android.data.ProfileStore
import com.swayconnect.android.data.StoredPairing
import com.swayconnect.protocol.Base64Url
import com.swayconnect.protocol.Connection
import com.swayconnect.protocol.FINGERPRINT_BYTES
import com.swayconnect.protocol.FrameCodec
import com.swayconnect.protocol.Limits
import com.swayconnect.protocol.PinMismatchException
import com.swayconnect.protocol.Profile
import com.swayconnect.protocol.Proofs
import com.swayconnect.protocol.Transport
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.rules.TemporaryFolder

/** The rig of the view-model flow tests: a temp profile store, transports that need no socket, and the model. */
internal abstract class ViewModelFlowTest {
    @get:Rule val directory = TemporaryFolder()

    protected val fingerprint = ByteArray(FINGERPRINT_BYTES) { 7 }
    protected val link =
        "swayconnect://pair?v=1&host=192.0.2.1&port=4000&fp=${Base64Url.encode(fingerprint)}" +
            "&secret=${Base64Url.encode(ByteArray(SECRET_BYTES) { 9 })}"
    protected val profile =
        Profile(host = "192.0.2.1", port = 4000, fp = Base64Url.encode(fingerprint), deviceId = "device", serverName = "desk")
    // Lazy: the rule creates the folder only when a test starts.
    protected val store by lazy { ProfileStore(File(directory.root, "profile.json"), MemorySecretsStore(null)) }
    protected val desktopCache by lazy { DesktopCache(File(directory.root, "last_desktop.json")) }
    protected val key = ByteArray(Proofs.KEY_BYTES) { 1 }
    protected val models = mutableListOf<MainViewModel>()
    protected val startedActivities = CoroutineScope(Dispatchers.Default)

    @After
    fun closeModels() {
        startedActivities.cancel()
        models.forEach { it.viewModelScope.cancel() }
    }

    /** A model with a stored pairing, a started activity and a session that shows its first desktop state. */
    protected suspend fun readySession(
        ops: String = DEFAULT_OPS,
        workspaces: String = "[]",
        transport: PipeTransport = PipeTransport(fingerprint),
        session: String? = null,
        topics: Map<String, String> = emptyMap(),
    ): Pair<MainViewModel, PipeTransport> {
        store.save(StoredPairing(profile, key))
        val model = modelWith(transport)
        startedActivities.launch { model.connection.connectWhileStarted() }
        transport.serveSession(profile, key, ops, workspaces, session, topics)
        // Not just Ready: the first state also ends a spinner, and that must not fall into the test.
        withTimeout(TIMEOUT_MS) { model.state.first { it.desktopLive } }
        return model to transport
    }

    /** A session that may drive, on workspaces 1 (focused), 2 and 3. */
    protected suspend fun drivingSession(): Pair<MainViewModel, PipeTransport> =
        readySession(ops = DRIVE_OPS, workspaces = workspaces(focused = 1, 1, 2, 3))

    /**
     * Proves that nothing else was sent before: a window.focus for [marker] must be the next client frame.
     * The spinner of a drive request on the same id would swallow the marker, so window ids stay above 100.
     */
    protected fun assertNextFrameIsMarker(model: MainViewModel, transport: PipeTransport, marker: Long) {
        model.windows.focusWindow(marker)
        val frame = transport.readClientFrame()
        assertEquals("window.focus", frame.op())
        assertEquals(marker, frame.windowId())
    }

    protected fun modelWith(transport: Transport): MainViewModel =
        MainViewModel(AppContainer(Dispatchers.IO, transport, store, desktopCache, defaultDeviceName = "Pixel 9"))
            .also { models += it }

    protected fun MainViewModel.beginPairingWithLink() {
        pairing.onLinkEdited(link)
        pairing.requestPairing()
    }
}

internal const val TIMEOUT_MS = 10_000L
internal const val AWAKE_LEFT_MS = 3_120_000L
internal const val SESSION_AWAKE =
    """{"keep_awake":{"active":true,"remaining_ms":$AWAKE_LEFT_MS,"holder":"this_device","default_duration_s":3600,""" +
        """"max_duration_s":7200,"max_continuous_s":14400,"cooldown_remaining_ms":null},"windows_inhibiting":0,"locked":false}"""
internal const val HOLD_WAIT_MS = 600L
internal const val RECONNECT_WAIT_MS = 700L
internal const val POLL_MS = 50L
internal const val DEFAULT_OPS = """["ping","state.subscribe","window.focus"]"""
internal const val DRIVE_OPS = """["ping","state.subscribe","workspace.focus","window.focus"]"""
internal const val AUDIO =
    """{"available":true,"max_volume_pct":100,"default_sink":1,"default_source":null,""" +
        """"sinks":[{"id":1,"description":"Line out","kind":"speaker","volume_pct":40,"muted":false,"available":true}],""" +
        """"sources":[],"truncated":false}"""
internal const val MEDIA =
    """{"players":[{"id":3,"name":"Chromium","app_id":null,"icon":null,"status":"playing","title":"Song","artist":null,""" +
        """"album":null,"can_play":true,"can_pause":true,"can_next":true,"can_previous":true}],"active_player_id":3,"truncated":false}"""
internal const val APPS =
    """{"apps":[{"entry_id":"firefox","name":"Firefox","generic_name":null,"keywords":[],"icon":null,"terminal":false,""" +
        """"risky":false}],"recent":[],"truncated":false}"""

internal fun window(id: Long, workspace: Long, focused: Boolean = false): String =
    """[{"id":$id,"workspace_id":$workspace,"app_id":"foot","title":null,"focused":$focused,"urgent":false,""" +
        """"floating":false,"fullscreen":false}]"""

internal fun workspaces(focused: Long, vararg ids: Long): String =
    ids.joinToString(",", "[", "]") { id ->
        """{"id":$id,"number":$id,"name":"$id","output":"DP-1","focused":${id == focused},"visible":${id == focused},"urgent":false}"""
    }
internal const val CLOSE_WAIT_MS = 5_000L
internal const val RETRY_WAIT_MS = 2_000L
internal const val SECRET_BYTES = 32

internal fun JsonObject.windowId(): Long = getValue("args").jsonObject.getValue("window_id").jsonPrimitive.long

internal fun JsonObject.op(): String = getValue("op").jsonPrimitive.content

internal val serverNonce = ByteArray(Proofs.NONCE_BYTES) { 3 }

internal fun hello(): JsonObject {
    val nonce = Base64Url.encode(serverNonce)
    return Json.parseToJsonElement("""{"type":"hello","protocol":{"min":1,"max":1},"nonce":"$nonce"}""").jsonObject
}

/** Every connect fails at once, like a computer that is switched off. */
internal class UnreachableTransport : Transport {
    val attempts = Semaphore(0)

    override fun open(host: String, port: Int, pinnedFingerprint: ByteArray): Connection {
        attempts.release()
        throw IOException("the host is unreachable")
    }
}

/** Every connect meets another certificate than the pinned one, as the TLS transport reports it. */
internal class WrongCertificateTransport : Transport {
    val opens = AtomicInteger(0)

    override fun open(host: String, port: Int, pinnedFingerprint: ByteArray): Connection {
        opens.incrementAndGet()
        throw PinMismatchException()
    }
}

/** A connect that returns only when the test lets it, like a host that does not answer. */
internal class BlockedTransport : Transport {
    val entered = CountDownLatch(1)
    val release = CountDownLatch(1)

    override fun open(host: String, port: Int, pinnedFingerprint: ByteArray): Connection {
        entered.countDown()
        release.await()
        throw IOException("the host did not answer")
    }
}

/** One connection over in-memory pipes. The test plays the server through [toClient] and [fromClient]. */
internal class PipeTransport(private val fingerprint: ByteArray, private val windows: String = "[]") : Transport {
    val opened = CountDownLatch(1)
    val closed = CountDownLatch(1)

    /** Released by every open after the first; each of those fails like an unreachable host. */
    val laterOpens = Semaphore(0)
    private val opens = AtomicInteger(0)
    val toClient = PipedOutputStream()
    private val clientInput = PipedInputStream(toClient, PIPE_BYTES)
    private val clientOutput = PipedOutputStream()
    val fromClient = PipedInputStream(clientOutput, PIPE_BYTES)

    override fun open(host: String, port: Int, pinnedFingerprint: ByteArray): Connection {
        if (opens.getAndIncrement() > 0) {
            laterOpens.release()
            throw IOException("the pipes serve one connection")
        }
        val streams = StreamConnection(clientInput, clientOutput, fingerprint)
        opened.countDown()
        return object : Connection by streams {
            override fun close() {
                streams.close()
                // A blocked piped read ignores the close of its own end. The end of the writer wakes it.
                toClient.close()
                closed.countDown()
            }
        }
    }

    fun send(frame: String) = FrameCodec.write(toClient, Json.parseToJsonElement(frame).jsonObject, Limits.MAX_FRAME_S2C_UNTIL_WELCOME)

    fun readClientFrame(): JsonObject = checkNotNull(FrameCodec.read(fromClient, CLIENT_FRAME_LIMIT)) { "the client closed" }

    fun sendDesktop(rev: Long, workspaces: String) =
        send("""{"type":"evt","event":"state.changed","data":{"topic":"desktop","rev":$rev,"data":${desktop(workspaces)}}}""")

    private fun desktop(workspaces: String) =
        """{"sway":{"online":true,"version":null},"workspaces":$workspaces,"windows":$windows,"truncated":false}"""

    /** The `state.subscribe` request of [serveSession]. */
    private var subscribe: JsonObject? = null

    fun subscribedTopics(): List<String> =
        checkNotNull(subscribe).getValue("args").jsonObject.getValue("topics").jsonArray.map { it.jsonPrimitive.content }

    /**
     * The server side up to a ready session: `hello`, a `welcome` with the right proof and [ops], the first desktop.
     * With [session] the server also offers topic `session` and answers its subscription with that state; so it does
     * for each topic of [topics] with its state.
     */
    fun serveSession(
        profile: Profile,
        key: ByteArray,
        ops: String,
        workspaces: String,
        session: String? = null,
        topics: Map<String, String> = emptyMap(),
    ) {
        FrameCodec.write(toClient, hello(), Limits.MAX_FRAME_S2C_UNTIL_WELCOME)
        val auth = readClientFrame()
        val clientNonce = checkNotNull(Base64Url.decode(auth.getValue("nonce").jsonPrimitive.content, Proofs.NONCE_BYTES))
        val proof = Proofs.serverProof(key, Proofs.context(fingerprint, serverNonce, clientNonce), profile.deviceId)
        val offered = (session?.let { mapOf("session" to it) }.orEmpty() + topics)
        val topicNames = (listOf("desktop") + offered.keys).joinToString(",", "[", "]") { "\"$it\"" }
        send(
            """{"type":"welcome","protocol":1,"device_id":"${profile.deviceId}","server_proof":"${Base64Url.encode(proof)}",""" +
                """"scopes":["state.read","control"],"ops":$ops,"topics":$topicNames,""" +
                """"read_only":false,"server":{"name":"desk","version":"0.1.0"},""" +
                """"limits":{"max_frame_c2s":16384,"max_frame_s2c":1048576,"idle_timeout_ms":90000}}"""
        )
        val request = readClientFrame().also { subscribe = it }
        val more = offered.entries.joinToString("") { (topic, state) -> """,{"topic":"$topic","rev":1,"data":$state}""" }
        val states = """[{"topic":"desktop","rev":1,"data":${desktop(workspaces)}}$more]"""
        send("""{"type":"res","id":${request.getValue("id")},"ok":true,"result":{"states":$states}}""")
    }

    /** The server side of `pair` up to `pairing.confirmed`: the owner answered yes at the desktop. */
    fun servePairing(secret: ByteArray) {
        FrameCodec.write(toClient, hello(), Limits.MAX_FRAME_S2C_UNTIL_WELCOME)
        val pair = readClientFrame()
        val clientNonce = checkNotNull(Base64Url.decode(pair.getValue("nonce").jsonPrimitive.content, Proofs.NONCE_BYTES))
        val context = Proofs.context(fingerprint, serverNonce, clientNonce)
        val key = Proofs.deviceKey(secret, context)
        val deviceId = Base64Url.encode(ByteArray(DEVICE_ID_BYTES) { 5 })
        val proof = Proofs.serverProof(key, context, deviceId)
        send(
            """{"type":"welcome","protocol":1,"device_id":"$deviceId","server_proof":"${Base64Url.encode(proof)}",""" +
                """"confirm_code":"${Proofs.confirmCode(key, context)}",""" +
                """"scopes":[],"ops":[],"topics":[],"read_only":false,"server":{"name":"desk","version":"0.1.0"},""" +
                """"limits":{"max_frame_c2s":16384,"max_frame_s2c":1048576,"idle_timeout_ms":90000}}"""
        )
        send("""{"type":"evt","event":"pairing.confirmed","data":{}}""")
    }

    private companion object {
        const val PIPE_BYTES = 1 shl 16
        const val DEVICE_ID_BYTES = 16
        const val CLIENT_FRAME_LIMIT = 16384
    }
}

/** Every connection gets `hello` and then `reject` with [code]. */
internal class RejectingTransport(private val fingerprint: ByteArray, private val code: String) : Transport {
    val opens = AtomicInteger(0)

    override fun open(host: String, port: Int, pinnedFingerprint: ByteArray): Connection {
        opens.incrementAndGet()
        val reject = Json.parseToJsonElement("""{"type":"reject","code":"$code","message":"from the test"}""").jsonObject
        val frames = ByteArrayOutputStream()
        FrameCodec.write(frames, hello(), Limits.MAX_FRAME_S2C_UNTIL_WELCOME)
        FrameCodec.write(frames, reject, Limits.MAX_FRAME_S2C_UNTIL_WELCOME)
        return StreamConnection(ByteArrayInputStream(frames.toByteArray()), ByteArrayOutputStream(), fingerprint)
    }
}

internal class StreamConnection(
    override val input: InputStream,
    override val output: OutputStream,
    override val fingerprint: ByteArray,
) : Connection {
    override fun close() {
        input.close()
        output.close()
    }
}
