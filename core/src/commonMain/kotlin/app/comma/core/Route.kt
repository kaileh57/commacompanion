package app.comma.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** One stretch of a real route: its line in the encoded polyline format, and the maneuver that begins it. */
@Serializable
data class RouteStep(val line: String, val turn: Turn, val road: String, val spoken: String? = null,
                     /** How long the service expects this stretch to take, or 0 when it did not say. */
                     val seconds: Int = 0,
                     /** Decimal places of [line]: Google writes 5, Valhalla 6. */
                     val precision: Int = 5)

/** A route along real streets, as a map service returned it. It is saved with the trip it belongs to. */
@Serializable
data class Route(val steps: List<RouteStep>, val seconds: Int,
                 /** Valhalla's own steps as compact JSON, kept for the car while the route is live, never in history. */
                 val osrm: String? = null)

object RouteCodec {
    private val json = Json { ignoreUnknownKeys = true }
    fun encode(route: Route): String = json.encodeToString(route)
    fun decode(text: String): Route? = runCatching { json.decodeFromString<Route>(text) }.getOrNull()
        ?.takeIf { it.steps.isNotEmpty() }
}

/** Reads the encoded polyline format: signed five-bit chunks of latitude and longitude deltas. */
fun decodeLine(text: String, precision: Int = 5): List<Point> {
    val scale = if (precision == 6) 1e6 else 1e5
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
        points.add(Point.at(lat / scale, lon / scale))
    }
    return points
}

/** Writes the encoded polyline format from latitude and longitude pairs, as map services do. */
fun encodeLine(coordinates: List<Pair<Double, Double>>, precision: Int = 5): String {
    val scale = if (precision == 6) 1e6 else 1e5
    val out = StringBuilder()
    var lastLat = 0L
    var lastLon = 0L
    fun put(delta: Long) {
        var v = if (delta < 0) (delta shl 1).inv() else delta shl 1
        while (v >= 0x20) {
            out.append(((0x20 or (v and 0x1f).toInt()) + 63).toChar())
            v = v shr 5
        }
        out.append((v.toInt() + 63).toChar())
    }
    coordinates.forEach { (lat, lon) ->
        val a = kotlin.math.round(lat * scale).toLong()
        val b = kotlin.math.round(lon * scale).toLong()
        put(a - lastLat); put(b - lastLon)
        lastLat = a; lastLon = b
    }
    return out.toString()
}
