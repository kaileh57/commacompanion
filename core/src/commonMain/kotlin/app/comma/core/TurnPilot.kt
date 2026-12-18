package app.comma.core

import kotlinx.serialization.json.*
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * The documents the phone writes to a comma running TurnPilot (`turnpilot/nav/CONTRACT.md`). Routes go in the
 * osrm shape: Valhalla's own steps, unchanged but for their voice instructions, so the car reads every lane and
 * banner the router gave.
 */
object TurnPilot {
    const val APP = "commacompanion"
    const val VERSION = "0.5.0"
    const val PROVIDER = "valhalla_osrm"
    /** The car refuses a document whose compact JSON is longer. */
    const val MAX_DOC_BYTES = 60_000
    /**
     * Past this the phone wraps the document in gzip. The car re-serializes a plain document's numbers, so the margin
     * absorbs any drift; a wrapper is only its id and a base64 string, so it may use the whole [MAX_DOC_BYTES].
     */
    const val GZ_ABOVE = 55_000
    const val MAX_POINTS = 20_000
    const val PRECISION = 6
    /** Below this speed in m/s a heading is noise, and the router is told none. */
    /** The car trusts its own bearing only at this speed or more (route_doc.HEADING_SPEED_MIN). */
    const val HEADING_SPEED_MIN = 3.0
    const val HEADING_TOLERANCE = 45

    private val compact = Json { encodeDefaults = false; explicitNulls = false }

    fun compact(doc: JsonElement) = compact.encodeToString(JsonElement.serializer(), doc)

    /** The contract's size: UTF-8 bytes of the compact JSON. */
    fun size(doc: JsonElement) = compact(doc).encodeToByteArray().size

    fun newId(now: Long) = "cc-$now-" + Random.nextLong().toULong().toString(16).padStart(16, '0').takeLast(8)

    /**
     * A route document. [steps] are Valhalla's `routes[0].legs[0].steps` from a `format=osrm` reply. [answers] and
     * [parent] are set when the route replaces another: an answer to the car's reroute request, or a new trip.
     */
    fun route(id: String, seq: Int, createdMs: Long, origin: Origin, destination: Destination, steps: JsonArray,
              answers: Long? = null, parent: String? = null): JsonObject = buildJsonObject {
        put("v", 1)
        put("id", id)
        put("seq", seq)
        answers?.let { put("answers", it) }
        parent?.let { put("parent", it) }
        put("created_ms", createdMs)
        put("provider", PROVIDER)
        put("precision", PRECISION)
        put("origin", origin.json())
        put("destination", destination.json())
        putJsonObject("osrm") { put("steps", prune(JsonArray(steps.map(::withoutVoice)))) }
    }

    /** The car reads a step's intersections only this near its end (`OPENING_WINDOW` 60 m, plus the contract's margin). */
    private const val KEEP_M = 80.0

    /**
     * Drops the intersections the car never reads, as `CONTRACT.md` (Pruning intersections) allows: every one but a
     * step's first that lies more than [KEEP_M] along the line from the step's end. A step whose line or locations do
     * not decode stays whole, so the car judges the document as the router made it.
     */
    fun prune(steps: JsonArray): JsonArray = JsonArray(steps.map { step -> (step as? JsonObject)?.let(::pruneStep) ?: step })

    private fun pruneStep(step: JsonObject): JsonObject {
        val crossings = step["intersections"] as? JsonArray ?: return step
        if (crossings.size < 2) return step
        val line = runCatching { geometry(step["geometry"]) }.getOrNull()?.takeIf { it.size >= 2 } ?: return step
        val toEnd = DoubleArray(line.size)
        for (i in line.size - 2 downTo 0) toEnd[i] = toEnd[i + 1] + line[i].distance(line[i + 1])
        val kept = ArrayList<JsonElement>(crossings.size)
        crossings.forEachIndexed { j, c ->
            if (j == 0) { kept += c; return@forEachIndexed }
            val at = ((c as? JsonObject)?.get("location") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }
            if (at == null || at.size < 2 || !inRange(at[1], at[0])) return step
            val spot = Point.at(at[1], at[0])
            var best = 0
            for (i in line.indices) if (line[i].distance(spot) <= line[best].distance(spot)) best = i
            if (toEnd[best] <= KEEP_M) kept += c
        }
        return JsonObject(step + ("intersections" to JsonArray(kept)))
    }

    /** A step's line: polyline6 text, or a GeoJSON LineString of [lon, lat] pairs. Null unless it reads cleanly. */
    private fun geometry(g: JsonElement?): List<Point>? = when (g) {
        is JsonPrimitive -> g.contentOrNull?.let(::strictLine)
        is JsonObject -> (g["coordinates"] as? JsonArray)?.map { pair ->
            val xy = (pair as JsonArray).map { it.jsonPrimitive.double }
            if (xy.size < 2 || !inRange(xy[1], xy[0])) return null
            Point.at(xy[1], xy[0])
        }
        else -> null
    }

    /**
     * A polyline as strictly as the car reads one: only the format's characters, a last value that ends cleanly,
     * whole latitude and longitude pairs, all on the globe.
     */
    private fun strictLine(text: String): List<Point>? {
        if (text.isEmpty() || text.any { it.code !in 63..126 }) return null
        if (text.last().code - 63 >= 0x20) return null
        val values = text.count { it.code - 63 < 0x20 }
        if (values % 2 != 0) return null
        val points = decodeLine(text, PRECISION)
        return points.takeIf { it.size == values / 2 && it.all { p -> inRange(p.lat, p.lon) } }
    }

    private fun inRange(lat: Double, lon: Double) = lat in -90.0..90.0 && lon in -180.0..180.0

    /** The same document naming the route it replaces. */
    fun withParent(doc: JsonObject, parent: String?) =
        if (parent == null || doc["parent"] != null) doc else JsonObject(doc + ("parent" to JsonPrimitive(parent)))

    fun cancel(id: String) = buildJsonObject { put("v", 1); put("cancel", true); put("id", id) }

    fun hello(seq: Int, now: Long) = buildJsonObject {
        put("v", 1); put("app", APP); put("ver", VERSION); put("link", "ble"); put("seq", seq); put("ts_ms", now)
    }

    private fun withoutVoice(step: JsonElement) =
        (step as? JsonObject)?.let { JsonObject(it - "voiceInstructions") } ?: step

    data class Origin(val lat: Double, val lon: Double, val heading: Int? = null) {
        fun json() = buildJsonObject { put("lat", lat); put("lon", lon); heading?.let { put("heading", it) } }
    }

    data class Destination(val lat: Double, val lon: Double, val name: String) {
        fun json() = buildJsonObject { put("lat", lat); put("lon", lon); put("name", name.take(NAME_MAX)) }
    }

    private const val NAME_MAX = 120

    /** The heading to route from: only a moving car's bearing means anything. */
    fun heading(bearing: Double?, speed: Double?) =
        if (bearing == null || speed == null || speed < HEADING_SPEED_MIN) null else (((bearing % 360) + 360) % 360).roundToInt() % 360
}

/** Valhalla with `format=osrm`, the router the car drives (`tools/turnpilot/valhalla_route.py`). */
object Valhalla {
    /** A route request. [avoid] is the turn the car could not take, so a reroute does not send it back there. */
    fun request(from: TurnPilot.Origin, to: TurnPilot.Destination, avoid: List<Pair<Double, Double>> = emptyList()) =
        buildJsonObject {
            putJsonArray("locations") {
                addJsonObject {
                    put("lat", from.lat); put("lon", from.lon)
                    from.heading?.let { put("heading", it); put("heading_tolerance", TurnPilot.HEADING_TOLERANCE) }
                }
                addJsonObject { put("lat", to.lat); put("lon", to.lon); put("type", "break") }
            }
            put("costing", "auto")
            put("format", "osrm")
            put("banner_instructions", true)
            put("voice_instructions", false)
            putJsonObject("directions_options") { put("units", "kilometers") }
            if (avoid.isNotEmpty()) putJsonArray("exclude_locations") {
                avoid.forEach { (lat, lon) -> addJsonObject { put("lat", lat); put("lon", lon) } }
            }
        }

    /** The steps and the app's own view of them, or null when the reply holds no route. */
    fun parse(reply: JsonObject): Found? {
        // The OSRM shape says "Ok" for a route; anything else is a refusal even if it carries one.
        if ((reply["code"] as? JsonPrimitive)?.contentOrNull.let { it != null && it != "Ok" }) return null
        val route = (reply["routes"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return null
        val legs = route["legs"] as? JsonArray ?: return null
        if (legs.size != 1) return null
        val steps = (legs[0] as? JsonObject)?.get("steps") as? JsonArray ?: return null
        val view = steps.mapNotNull { (it as? JsonObject)?.let(::step) }
        if (view.size != steps.size || view.isEmpty()) return null
        val seconds = route.number("duration") ?: view.sumOf { it.seconds }.toDouble()
        return Found(steps, Route(view, seconds.roundToInt(), TurnPilot.compact(steps)), route.number("distance") ?: 0.0)
    }

    class Found(val steps: JsonArray, val route: Route, val meters: Double)

    private fun step(json: JsonObject): RouteStep? {
        val line = line(json["geometry"]) ?: return null
        val maneuver = json["maneuver"] as? JsonObject ?: return null
        val modifier = maneuver.text("modifier").orEmpty()
        val turn = when {
            maneuver.text("type") == "arrive" -> Turn.Arrive
            "left" in modifier || modifier == "uturn" -> Turn.Left
            "right" in modifier -> Turn.Right
            else -> Turn.Ahead
        }
        val road = listOf("name", "ref", "destinations").firstNotNullOfOrNull { json.text(it)?.takeIf(String::isNotBlank) }
        val spoken = maneuver.text("instruction")?.trim()?.removeSuffix(".")
        return RouteStep(line, turn, road ?: spoken.orEmpty(), spoken?.ifEmpty { null },
            (json.number("duration") ?: 0.0).roundToInt(), TurnPilot.PRECISION)
    }

    /** Valhalla writes polyline6 by default; GeoJSON, which the car also reads, is redrawn as polyline6 for the map. */
    private fun line(geometry: JsonElement?): String? = when (geometry) {
        is JsonPrimitive -> geometry.contentOrNull
        is JsonObject -> (geometry["coordinates"] as? JsonArray)?.map { pair ->
            val (lon, lat) = (pair as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.doubleOrNull }?.takeIf { it.size >= 2 } ?: return null
            lat to lon
        }?.let { encodeLine(it, TurnPilot.PRECISION) }
        else -> null
    }

    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
    private fun JsonObject.number(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
}

/** A Valhalla route address the driver typed, made whole: https only, ending in /route. Null if it is not one. */
fun routingServer(text: String): String? {
    val t = text.trim().trimEnd('/')
    if (!t.startsWith("https://") || t.length <= "https://".length || t.any { it.isWhitespace() }) return null
    val host = t.removePrefix("https://").substringBefore('/')
    if (host.isEmpty() || '.' !in host && !host.startsWith("localhost")) return null
    val whole = "https://" + host.lowercase() + t.removePrefix("https://").removePrefix(host)
    return if (whole.endsWith("/route")) whole else "$whole/route"
}
