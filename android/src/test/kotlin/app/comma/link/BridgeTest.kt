package app.comma.link

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.io.File
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Software keys, as a test stands in for the Android Keystore. */
class TestKeys : PhoneKeys {
    private val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    override val static: ByteArray = Crypto.random(32)
    override val spki: ByteArray = pair.public.encoded
    override fun sign(data: ByteArray): ByteArray =
        Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(data); sign() }
}

/**
 * Talks to sunnypilot's own Bluetooth engine, run from the turnpilot repository by `tools/turnpilot/ble_device.py`.
 * It is skipped when that repository or its Python is not on this machine.
 */
@RunWith(Parameterized::class)
class BridgeTest(private val alg: String) {
    private val turnpilot = File(System.getProperty("user.dir"), "../../turnpilot").canonicalFile
    private val python = File(turnpilot, ".venv/bin/python")
    private val script = File(System.getProperty("user.dir"), "../tools/turnpilot/ble_device.py").canonicalFile
    private lateinit var process: Process
    private val lines = LinkedBlockingQueue<String>()
    @Volatile private var wire: Wire? = null

    @Before
    fun start() {
        assumeTrue("needs ../turnpilot/.venv", python.canExecute() && script.isFile)
        process = ProcessBuilder(python.path, script.path, "185", alg).directory(turnpilot).redirectErrorStream(false).start()
        Thread {
            process.inputStream.bufferedReader().forEachLine { line ->
                val (cmd, arg) = line.split(" ", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                when (cmd) {
                    "notify" -> wire?.onFrame(hex(arg))
                    "disconnect" -> wire?.close(LinkError("disconnected"))
                    else -> lines.put(line)
                }
            }
        }.apply { isDaemon = true }.start()
    }

    @After
    fun stop() { if (::process.isInitialized) process.destroy() }

    private fun command(line: String) = synchronized(this) {
        process.outputStream.write("$line\n".toByteArray()); process.outputStream.flush()
    }

    private fun answer(prefix: String): String {
        val line = lines.poll(20, TimeUnit.SECONDS) ?: error("no $prefix from the engine")
        assertTrue(line, line == prefix || line.startsWith("$prefix "))
        return line.removePrefix(prefix).trim()
    }

    private fun newWire() = Wire(Wire.newLinkId()) { command("write ${hex(it)}") }.also { it.maxFrame = 182; wire = it }

    @Test
    fun pairsCallsResumesAndRefusesWrongCodes() = runBlocking {
        val keys = TestKeys()
        command("open")
        val code = answer("code")

        val wrong = newWire()
        val refused = runCatching { Handshake.pair(wrong, if (code == "00000001") "00000002" else "00000001", keys, "Pixel") {} }
        assertEquals(4, (refused.exceptionOrNull() as? CommaRefused)?.code)

        var shown = ""
        val (session, grant) = Handshake.pair(newWire(), code, keys, "Pixel 9") { shown = it }
        assertEquals(answer("prompt"), shown)
        println("INTEROP code=$code check=$shown link=${grant.name} static=${grant.static.take(6)}")
        command("grants"); assertEquals("1", answer("grants"))
        val reader = launch(Dispatchers.IO) { runCatching { session.run() } }

        val status = session.call("params.get", buildJsonObject { putJsonArray("keys") { add("TurnPilotNavStatus") } })
        assertEquals("idle", status.jsonObject["values"]!!.jsonObject["TurnPilotNavStatus"]!!.jsonObject["route"]!!.jsonObject["state"]!!.jsonPrimitive.content)

        // A document at the car's 60,000-byte limit crosses many frames and fits the link's 65,536-byte message cap.
        val route = buildJsonObject { put("v", 1); put("gz", "A".repeat(59_980)) }
        session.call("params.set", buildJsonObject { putJsonObject("values") { put("TurnPilotRoute", route); put("NavigationEnabled", true) } })
        command("param TurnPilotRoute"); assertEquals(route, Json.parseToJsonElement(answer("param")))

        val sub = session.call("telemetry.subscribe", buildJsonObject { putJsonObject("topics") { putJsonObject("trip") { put("hz", 1) } } })
        assertEquals(1.0, sub.jsonObject["subscribed"]!!.jsonObject["trip"]!!.jsonPrimitive.double, 0.0)
        val pushed = async { withTimeout(10_000) { session.telemetry.first() } }
        yield()
        command("""trip {"id":"t1","state":"active","pose":{"lat":32.7,"lng":-117.1,"bearing":90.0,"v_ego":11.2}}""")
        assertEquals("trip", pushed.await()["t"]!!.jsonPrimitive.content)

        command("drop")
        reader.cancelAndJoin()
        val again = Handshake.resume(newWire(), keys, grant)
        val readerAgain = launch(Dispatchers.IO) { runCatching { again.run() } }
        val list = again.call("phones.list")
        assertEquals("Pixel 9", list.jsonArray.single().jsonObject["name"]!!.jsonPrimitive.content)
        command("drop")
        readerAgain.cancelAndJoin()

        // A comma that forgot this phone says so, and the app offers pairing again.
        command("forget"); answer("forgot")
        val forgotten = runCatching { Handshake.resume(newWire(), keys, grant) }
        assertEquals(8, (forgotten.exceptionOrNull() as? CommaRefused)?.code)
        command("quit")
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}") fun keys() = listOf("RS256", "ES256")
        fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
        fun hex(text: String) = ByteArray(text.length / 2) { text.substring(2 * it, 2 * it + 2).toInt(16).toByte() }
    }
}
