package app.comma.link

/**
 * Noise_KK_25519_ChaChaPoly_SHA256, initiator side only, as sunnypilot's `system/ble/noise.py` runs it. A paired
 * phone resumes with it: both sides already know each other's static key.
 */
internal class NoiseKK(private val s: ByteArray, private val rs: ByteArray, private val e: ByteArray = Crypto.random(32),
                       prologue: ByteArray = PROLOGUE) {
    private var h = PROTOCOL
    private var ck = PROTOCOL
    private var k = ByteArray(0)
    private var n = 0L
    private var step = 0

    init {
        mixHash(prologue)
        mixHash(Crypto.x25519Public(s))
        mixHash(rs)
    }

    private fun mixHash(data: ByteArray) { h = Crypto.sha256(h, data) }

    private fun mixKey(ikm: ByteArray) {
        val (a, b) = hkdf2(ck, ikm)
        ck = a; k = b; n = 0
    }

    /** -> e, es, ss, with [payload] sealed under the keys so far. */
    fun write(payload: ByteArray): ByteArray {
        if (step != 0) throw LinkError("write out of order")
        val ePub = Crypto.x25519Public(e)
        mixHash(ePub)
        mixKey(Crypto.x25519(e, rs))
        mixKey(Crypto.x25519(s, rs))
        val ct = Crypto.seal(k, Crypto.nonce(n++), payload, h)
        mixHash(ct)
        step = 1
        return ePub + ct
    }

    /** <- e, ee, se. Returns the comma's payload. */
    fun read(message: ByteArray): ByteArray {
        if (step != 1) throw LinkError("read out of order")
        if (message.size < 32 + 16) throw LinkError("short handshake message")
        val re = message.copyOf(32)
        mixHash(re)
        mixKey(Crypto.x25519(e, re))
        mixKey(Crypto.x25519(s, re))
        val body = message.copyOfRange(32, message.size)
        val pt = Crypto.open(k, Crypto.nonce(n++), body, h)
        mixHash(body)
        step = 2
        return pt
    }

    /** The phone's send key, then its receive key. */
    fun split(): Pair<ByteArray, ByteArray> {
        if (step != 2) throw LinkError("handshake not finished")
        return hkdf2(ck, ByteArray(0))
    }

    companion object {
        /** Exactly 32 bytes, so h starts as the name itself. */
        val PROTOCOL = "Noise_KK_25519_ChaChaPoly_SHA256".toByteArray()
        val PROLOGUE = "sunnylink-ble-v1".toByteArray()

        fun hkdf2(ck: ByteArray, ikm: ByteArray): Pair<ByteArray, ByteArray> {
            val temp = Crypto.hmac256(ck, ikm)
            val out1 = Crypto.hmac256(temp, byteArrayOf(1))
            return out1 to Crypto.hmac256(temp, out1, byteArrayOf(2))
        }
    }
}
