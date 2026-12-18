package app.comma.link

import app.comma.core.TurnPilot
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream

class TooLarge(bytes: Int) : Exception("Route too long for the car ($bytes bytes)")

/** The document as it goes over the link: plain, or gzipped once it nears the car's size limit. */
object RouteDocs {
    /** Java's gzip header carries no file time, as the contract's own sender writes it (`mtime=0`). */
    fun gzip(data: ByteArray): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(data) } }.toByteArray()

    /** The id stays on the wrapper too, so a refusal of the wrapper still names the route. */
    fun wrap(doc: JsonObject) = buildJsonObject {
        put("v", 1)
        (doc["id"] as? JsonPrimitive)?.content?.let { put("id", it) }
        put("gz", java.util.Base64.getEncoder().encodeToString(gzip(TurnPilot.compact(doc).toByteArray())))
    }

    fun forCar(doc: JsonObject): JsonObject {
        if (TurnPilot.size(doc) <= TurnPilot.GZ_ABOVE) return doc
        val wrapped = wrap(doc)
        val size = TurnPilot.size(wrapped)
        if (size > TurnPilot.MAX_DOC_BYTES) throw TooLarge(size)
        return wrapped
    }
}
