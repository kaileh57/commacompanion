package app.comma.link

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class RpcError(val code: Int, message: String) : Exception(message)

/**
 * An open, authenticated link: JSON-RPC calls and the telemetry the comma pushes. [run] reads the link until it
 * closes; calls made before it closes fail with the reason.
 */
class Session internal constructor(private val wire: Wire, private val records: Records) {
    private val pending = ConcurrentHashMap<Int, CompletableDeferred<JsonObject>>()
    private val ids = AtomicInteger(1)
    private val lock = Mutex()
    // A slow reader of telemetry loses old snapshots; it never holds up the replies behind them.
    private val pushed = MutableSharedFlow<JsonObject>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Telemetry envelopes: `{"t": topic, "ts": ms, "d": data}`. */
    val telemetry: SharedFlow<JsonObject> = pushed

    suspend fun run() {
        var cause: Throwable? = null
        try {
            while (true) {
                val inner = records.open(wire.receive(Long.MAX_VALUE))
                if (inner.isEmpty()) throw LinkError("empty record")
                val body = Json.parseToJsonElement(inner.copyOfRange(1, inner.size).decodeToString()).jsonObject
                when (inner[0].toInt() and 0xFF) {
                    Msg.RPC -> (body["id"] as? JsonPrimitive)?.intOrNull?.let { pending.remove(it)?.complete(body) }
                    Msg.TELEMETRY -> pushed.tryEmit(body)
                    else -> throw LinkError("unexpected record")
                }
            }
        } catch (e: ClosedReceiveChannelException) {
            cause = LinkError("disconnected")
        } catch (e: Exception) {
            cause = e
            throw e
        } finally {
            val reason = cause ?: LinkError("disconnected")
            pending.values.forEach { it.completeExceptionally(reason) }
            pending.clear()
            wire.close(reason)
        }
    }

    /** One call. Returns `result`, or throws the comma's error. */
    suspend fun call(method: String, params: JsonObject = JsonObject(emptyMap()), timeoutMs: Long = CALL_MS): JsonElement {
        val id = ids.getAndIncrement()
        val answer = CompletableDeferred<JsonObject>()
        pending[id] = answer
        val body = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }.toString().toByteArray()
        try {
            lock.withLock { wire.send(records.seal(byteArrayOf(Msg.RPC.toByte()) + body)) }
            val reply = withTimeoutOrNull(timeoutMs) { answer.await() } ?: throw LinkError("no answer to $method")
            (reply["error"] as? JsonObject)?.let {
                throw RpcError((it["code"] as? JsonPrimitive)?.intOrNull ?: 0, (it["message"] as? JsonPrimitive)?.contentOrNull ?: "")
            }
            return reply["result"] ?: JsonNull
        } finally {
            pending.remove(id)
        }
    }

    fun close() = wire.close()

    companion object { const val CALL_MS = 10_000L }
}
