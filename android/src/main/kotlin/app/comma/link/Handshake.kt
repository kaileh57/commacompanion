package app.comma.link

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec

/** The phone's own keys: a static X25519 key for resuming, and a P-256 key that signs once, at pairing. */
interface PhoneKeys {
    val static: ByteArray
    val spki: ByteArray
    /** ES256 over [data], DER encoded. */
    fun sign(data: ByteArray): ByteArray
}

/** What the phone keeps about a comma it paired with. */
@Serializable
data class CommaGrant(val static: String, val spki: String, val alg: String, val dongleId: String? = null,
                      val serial: String? = null) {
    /** The name sunnypilot shows for itself: "comma" and the first four characters of its id. */
    val name get() = (dongleId?.takeIf { it.isNotBlank() && it != UNREGISTERED } ?: serial)
        ?.let { "comma ${it.take(4)}" } ?: "comma"

    companion object { private const val UNREGISTERED = "UnregisteredDevice" }
}

class Denied(answer: Int) : Exception(if (answer == 2) "Denied on the comma" else "No answer on the comma")

/** The two ways into a session: the first pairing with the code, and every later connection. */
internal object Handshake {
    private val KEYS_INFO = "sunnylink-ble-connect-v1 keys".toByteArray()
    private val SIGNED_TAG = "sunnylink-ble-keys-v1".toByteArray() + 0
    private const val ALLOW_WAIT_MS = 40_000L
    private const val MAX_NAME = 80

    /**
     * Pairs with the eight-digit [code] the comma shows. [onCheck] receives the six digits the comma shows next to
     * its Allow button; the driver compares them and taps Allow there.
     */
    suspend fun pair(wire: Wire, code: String, keys: PhoneKeys, name: String,
                     onCheck: suspend (String) -> Unit): Pair<Session, CommaGrant> {
        val start = byteArrayOf(Msg.PROTO.toByte())
        wire.send(byteArrayOf(Msg.CONNECT_START.toByte()) + start)
        val window = wire.expect(Msg.CONNECT_WINDOW)
        if (window.size != 26 || window[0].toInt() != Msg.PROTO || window[1].toInt() != Msg.PAKE_SUITE) throw CommaRefused(3)
        val sid = window.copyOfRange(2, 26)
        val cp = Cpace(true, code.toByteArray(Charsets.US_ASCII), sid, start, window)
        wire.send(byteArrayOf(Msg.PAKE_A.toByte()) + cp.public)
        val yb = wire.expect(Msg.PAKE_B)
        if (yb.size != 32) throw LinkError("share size")
        val isk = cp.isk(yb)
        val ta = cp.tag(isk)
        wire.send(byteArrayOf(Msg.CONFIRM_A.toByte()) + ta)
        val tb = wire.expect(Msg.CONFIRM_B)
        if (!cp.check(isk, yb, tb)) throw LinkError("the comma's confirmation failed")
        val th = Crypto.sha256(start, window, cp.public, yb, ta, tb)
        val okm = Crypto.hkdf(isk, sid, KEYS_INFO, 68)
        val records = Records(okm.copyOf(32), okm.copyOfRange(32, 64), wire.linkId)
        wire.cap(true)
        val check = (java.nio.ByteBuffer.wrap(okm, 64, 4).int.toLong() and 0xFFFFFFFFL) % 1_000_000
        onCheck("%06d".format(check))
        val answer = record(wire, records, Msg.DECISION, ALLOW_WAIT_MS)
        if (answer.firstOrNull()?.toInt() != Msg.ALLOW) throw Denied(answer.firstOrNull()?.toInt() ?: 0)
        val device = Json.parseToJsonElement(record(wire, records, Msg.DEVICE_KEYS).decodeToString()).jsonObject
        val spki = Crypto.unb64(device.str("spki"))
        val static = Crypto.unb64(device.str("static"))
        val alg = device.str("alg")
        if (static.size != 32 || !verify(alg, spki, signed('D', th, spki, static), Crypto.unb64(device.str("sig")))) {
            throw LinkError("the comma's keys did not verify")
        }
        val ownStatic = Crypto.x25519Public(keys.static)
        val doc = buildJsonObject {
            put("v", 1)
            put("spki", Crypto.b64(keys.spki))
            put("alg", "ES256")
            put("static", Crypto.b64(ownStatic))
            putJsonObject("id") { put("name", name.toByteArray().let { if (it.size <= MAX_NAME) name else "phone" }) }
            put("sig", Crypto.b64(keys.sign(signed('P', th, keys.spki, ownStatic))))
        }
        send(wire, records, Msg.PHONE_KEYS, doc.toString().toByteArray())
        val result = record(wire, records, Msg.GRANT_RESULT)
        if (result.firstOrNull()?.toInt() != Msg.GRANT_ADDED) throw LinkError("the comma keeps eight phones at most")
        val ids = device["id"] as? JsonObject
        val grant = CommaGrant(Crypto.b64(static), Crypto.b64(spki), alg, ids?.opt("dongle_id"), ids?.opt("serial"))
        return Session(wire, records) to grant
    }

    /** Every later connection: Noise KK on the two static keys, with no code and no prompt on the comma. */
    suspend fun resume(wire: Wire, keys: PhoneKeys, grant: CommaGrant): Session {
        val hs = NoiseKK(keys.static, Crypto.unb64(grant.static))
        wire.send(byteArrayOf(Msg.RESUME_1.toByte()) + hs.write(byteArrayOf(Msg.PROTO.toByte())))
        val reply = hs.read(wire.expect(Msg.RESUME_2))
        if (!reply.contentEquals(byteArrayOf(Msg.RESUMED.toByte()))) throw LinkError("resume refused")
        val (send, recv) = hs.split()
        wire.cap(true)
        return Session(wire, Records(send, recv, wire.linkId))
    }

    private suspend fun record(wire: Wire, records: Records, type: Int, timeoutMs: Long = Wire.STEP_MS): ByteArray {
        val inner = records.open(wire.receive(timeoutMs))
        if (inner.isEmpty() || inner[0].toInt() and 0xFF != type) throw LinkError("expected record $type")
        return inner.copyOfRange(1, inner.size)
    }

    private suspend fun send(wire: Wire, records: Records, type: Int, body: ByteArray) =
        wire.send(records.seal(byteArrayOf(type.toByte()) + body))

    fun signed(role: Char, th: ByteArray, spki: ByteArray, static: ByteArray) =
        SIGNED_TAG + role.code.toByte() + th + Crypto.sha256(spki) + static

    fun verify(alg: String, spki: ByteArray, data: ByteArray, sig: ByteArray): Boolean = runCatching {
        val (keyAlg, sigAlg) = when (alg) {
            "RS256" -> "RSA" to "SHA256withRSA"
            "ES256" -> "EC" to "SHA256withECDSA"
            else -> return false
        }
        val key = KeyFactory.getInstance(keyAlg).generatePublic(X509EncodedKeySpec(spki))
        Signature.getInstance(sigAlg).run { initVerify(key); update(data); verify(sig) }
    }.getOrDefault(false)

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull ?: throw LinkError("no $key")
    private fun JsonObject.opt(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
}
