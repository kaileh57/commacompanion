package app.comma.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One stretch of a real route: its line in the encoded polyline format, and the maneuver that begins it. */
@Serializable
data class RouteStep(val line: String, val turn: Turn, val road: String, val spoken: String? = null,
                     /** How long the service expects this stretch to take, or 0 when it did not say. */
                     val seconds: Int = 0)

/** A route along real streets, as a map service returned it. It is saved with the trip it belongs to. */
@Serializable
data class Route(val steps: List<RouteStep>, val seconds: Int)

object RouteCodec {
    private val json = Json { ignoreUnknownKeys = true }
    fun encode(route: Route): String = json.encodeToString(route)
    fun decode(text: String): Route? = runCatching { json.decodeFromString<Route>(text) }.getOrNull()
        ?.takeIf { it.steps.isNotEmpty() }
}

private const val PRECISION = 1e5

/** Reads the encoded polyline format: signed five-bit chunks of latitude and longitude deltas. */
fun decodeLine(text: String): List<Point> {
    val points = mutableListOf<Point>()
    var i = 0
    var lat = 0
    var lon = 0
    fun next(): Int {
        var shift = 0
        var value = 0
        do {
            val chunk = text[i++].code - 63
            value = value or ((chunk and 0x1f) shl shift)
            shift += 5
        } while (chunk >= 0x20 && i < text.length)
        return if (value and 1 != 0) (value shr 1).inv() else value shr 1
    }
    while (i < text.length) {
        lat += next()
        if (i >= text.length) break
        lon += next()
        points.add(Point.at(lat / PRECISION, lon / PRECISION))
    }
    return points
}
