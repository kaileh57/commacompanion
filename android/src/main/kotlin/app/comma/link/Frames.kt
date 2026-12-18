package app.comma.link

/**
 * Framing and records of sunnypilot's Bluetooth link (`system/ble/link.py`). A frame is a flags byte, the
 * two-byte link id and a chunk; a record is one ChaCha20-Poly1305 message under the session keys.
 */
internal object Frames {
    const val MORE = 0x01
    const val HEADER = 3
    const val MTU_MIN = 23
    /** Bluetooth caps an attribute value at 512 bytes, whatever the MTU. */
    const val MAX_ATT_VALUE = 512
    const val PRE_SESSION_CAP = 1024
    const val SESSION_CAP = 65536

    /** [maxFrame] is the ATT payload, the MTU less three; each frame spends three bytes of it on the header. */
    fun split(message: ByteArray, linkId: Int, maxFrame: Int): List<ByteArray> {
        val frame = minOf(maxFrame, MAX_ATT_VALUE)
        if (linkId !in 1..0xFFFF) throw LinkError("link id")
        if (frame < MTU_MIN - 3 || message.isEmpty()) throw LinkError("frame size or empty message")
        val size = frame - HEADER
        val chunks = (message.indices step size).map { message.copyOfRange(it, minOf(it + size, message.size)) }
        return chunks.mapIndexed { i, c ->
            byteArrayOf(if (i < chunks.lastIndex) MORE.toByte() else 0, (linkId shr 8).toByte(), linkId.toByte()) + c
        }
    }

    fun linkOf(frame: ByteArray) = if (frame.size < HEADER) -1
        else ((frame[1].toInt() and 0xFF) shl 8) or (frame[2].toInt() and 0xFF)
}

/** Joins frames back into messages. Frames for another phone's link id are not this reassembler's to see. */
internal class Reassembler(private val linkId: Int, var cap: Int = Frames.PRE_SESSION_CAP) {
    private val buf = java.io.ByteArrayOutputStream()

    fun feed(frame: ByteArray): ByteArray? {
        val flags = frame.getOrNull(0)?.toInt()?.and(0xFF) ?: -1
        if (frame.size <= Frames.HEADER || flags and Frames.MORE.inv() != 0 || Frames.linkOf(frame) != linkId) {
            buf.reset()
            throw LinkError("malformed frame")
        }
        buf.write(frame, Frames.HEADER, frame.size - Frames.HEADER)
        if (buf.size() > cap) {
            buf.reset()
            throw LinkError("message over cap")
        }
        if (flags and Frames.MORE != 0) return null
        return buf.toByteArray().also { buf.reset() }
    }
}

/** One direction pair of session keys. Each side rekeys every [interval] messages. */
internal class Records(private var send: ByteArray, private var recv: ByteArray, linkId: Int,
                       private val interval: Long = REKEY_INTERVAL) {
    private val aad = byteArrayOf(TYPE.toByte(), (linkId shr 8).toByte(), linkId.toByte())
    private var ns = 0L
    private var nr = 0L

    @Synchronized
    fun seal(inner: ByteArray): ByteArray {
        if (ns != 0L && ns % interval == 0L) send = rekey(send)
        val ct = Crypto.seal(send, Crypto.nonce(ns), inner, aad)
        ns++
        return byteArrayOf(TYPE.toByte()) + ct
    }

    @Synchronized
    fun open(record: ByteArray): ByteArray {
        if (record.size < 1 + 1 + 16 || record[0].toInt() and 0xFF != TYPE) throw LinkError("not a record")
        if (nr != 0L && nr % interval == 0L) recv = rekey(recv)
        val inner = Crypto.open(recv, Crypto.nonce(nr), record.copyOfRange(1, record.size), aad)
        nr++
        return inner
    }

    companion object {
        const val TYPE = 0x20
        const val REKEY_INTERVAL = 65536L
        // Encrypting 32 zero bytes under the last nonce, 2^64 - 1, gives the next key.
        fun rekey(key: ByteArray) = Crypto.seal(key, Crypto.nonce(-1L), ByteArray(32), ByteArray(0)).copyOf(32)
    }
}
