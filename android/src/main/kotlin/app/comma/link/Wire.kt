package app.comma.link

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

/** Message types of sunnypilot's Bluetooth link (`system/ble/session.py`). */
internal object Msg {
    const val PROTO = 1
    const val PAKE_SUITE = 1
    const val CONNECT_START = 0x01
    const val CONNECT_WINDOW = 0x02
    const val PAKE_A = 0x03
    const val PAKE_B = 0x04
    const val CONFIRM_A = 0x05
    const val CONFIRM_B = 0x06
    const val RESUME_1 = 0x10
    const val RESUME_2 = 0x11
    const val ERROR = 0x7F
    const val DECISION = 0x30
    const val DEVICE_KEYS = 0x31
    const val PHONE_KEYS = 0x32
    const val GRANT_RESULT = 0x33
    const val RPC = 0x40
    const val TELEMETRY = 0x60
    const val ALLOW = 1
    const val GRANT_ADDED = 1
    const val RESUMED = 1
}

/** Why the comma ended a connection, in words for the phone's screen. */
class CommaRefused(val code: Int) : Exception(when (code) {
    1 -> "Open Connect phone on the comma"
    2 -> "Another phone is connecting"
    3 -> "Update the comma or this app"
    4 -> "Wrong code"
    5 -> "Too many wrong codes"
    6 -> "Timed out"
    8 -> "The comma forgot this phone"
    else -> "The comma refused ($code)"
})

/**
 * One link id's messages over a frame transport. The comma notifies every connected phone on one
 * characteristic, so frames for another link id are skipped here, as sunnypilot's own client does.
 */
internal class Wire(val linkId: Int, private val write: suspend (ByteArray) -> Unit) {
    private val reasm = Reassembler(linkId)
    private val inbox = Channel<ByteArray>(Channel.UNLIMITED)
    var maxFrame = Frames.MTU_MIN - 3

    fun cap(session: Boolean) { reasm.cap = if (session) Frames.SESSION_CAP else Frames.PRE_SESSION_CAP }

    /** Feed every notification here. A malformed frame ends the link. */
    fun onFrame(frame: ByteArray) {
        if (Frames.linkOf(frame) != linkId) return
        try {
            reasm.feed(frame)?.let { inbox.trySend(it) }
        } catch (e: LinkError) {
            inbox.close(e)
        }
    }

    fun close(cause: Throwable? = null) { inbox.close(cause) }

    suspend fun send(message: ByteArray) = Frames.split(message, linkId, maxFrame).forEach { write(it) }

    /** The next message. A timeout is the link's own error: a coroutine timeout would read as cancellation. */
    suspend fun receive(timeoutMs: Long = STEP_MS): ByteArray =
        withTimeoutOrNull(timeoutMs) { inbox.receive() } ?: throw LinkError("the comma stopped answering")

    /** A clear message of [type], or the comma's error. */
    suspend fun expect(type: Int, timeoutMs: Long = STEP_MS): ByteArray {
        val msg = receive(timeoutMs)
        val t = msg[0].toInt() and 0xFF
        if (t == Msg.ERROR) throw CommaRefused(msg.getOrNull(1)?.toInt() ?: 0)
        if (t != type) throw LinkError("expected message $type, got $t")
        return msg.copyOfRange(1, msg.size)
    }

    companion object {
        const val STEP_MS = 10_000L
        fun newLinkId() = 1 + java.security.SecureRandom().nextInt(0xFFFF)
    }
}
