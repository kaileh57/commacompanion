package app.comma.navigation

import app.comma.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * OpenStreetMap search and routing, used whenever a comma is paired: the car drives only OSM routes, and the preview
 * must draw the exact line it is sent. Photon answers typed text; Valhalla gives the route. Both are free public
 * services, so the app asks only on a typing pause or a pick, and keeps every answer for the session.
 */
internal object Osm {
    const val ATTRIBUTION = "© OpenStreetMap contributors"
    private const val PHOTON = "https://photon.komoot.io/api/"
    /** FOSSGIS's public Valhalla, the one the car's own tools use, unless the driver names another. */
    const val VALHALLA = "https://valhalla1.openstreetmap.de/route"
    /** The driver's own routing server, from Location & Nav. Routes from another server are not reused. */
    @Volatile var server: String? = null
        set(value) {
            if (value == field) return
            field = value
            synchronized(routes) { routes.clear() }
        }
    private const val AGENT = "commacompanion/${TurnPilot.VERSION} (+https://github.com/kaileh57/commacompanion)"
    private const val ROWS = 8
    private const val CONNECT_MS = 6_000
    private const val READ_MS = 12_000
    private const val REMEMBERED = 64
    /** Routes from starts this close together are the same route. */
    private const val SPOT = 50.0

    private val searches = object : LinkedHashMap<String, List<Place>>(REMEMBERED, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, List<Place>>) = size > REMEMBERED
    }
    private val routes = object : LinkedHashMap<String, Valhalla.Found>(16, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, Valhalla.Found>) = size > 16
    }

    /** The volunteer servers take one request a second from a client: calls wait their turn, reroutes included. */
    private val gate = Mutex()
    /** Why the last call gave nothing, in the driver's words: the app shows it rather than a silent blank. */
    @Volatile var failure: String? = null
        private set
    private var last = 0L
    private const val SPACING_MS = 1_000L

    private suspend fun paced(url: String, body: JsonObject? = null) = gate.withLock {
        delay(last + SPACING_MS - System.currentTimeMillis())
        withContext(Dispatchers.IO) { call(url, body) }.also { last = System.currentTimeMillis() }
    }

    private fun call(url: String, body: JsonObject? = null): JsonObject? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = CONNECT_MS
            c.readTimeout = READ_MS
            c.setRequestProperty("User-Agent", AGENT)
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            if (code == HttpURLConnection.HTTP_OK) {
                failure = null
                Json.parseToJsonElement(c.inputStream.bufferedReader().readText()).jsonObject
            } else {
                failure = if (code == HTTP_BUSY) "Routing server busy" else if (code in 400..499) "No route found"
                    else "Routing server error $code"
                null
            }
        } finally {
            c.disconnect()
        }
    } catch (e: java.io.IOException) {
        failure = "Routing server unreachable"
        null
    } catch (e: Exception) {
        failure = "Routing server sent no route"
        null
    }

    private const val HTTP_BUSY = 429

    /** Places matching [text], nearest [near] first. */
    suspend fun suggest(text: String, near: Point?): List<Place> {
        val key = text.lowercase() + (near?.let { "@${Math.round(it.x / SPOT)},${Math.round(it.y / SPOT)}" } ?: "")
        synchronized(searches) { searches[key] }?.let { return it }
        val bias = near?.let { "&lat=%.4f&lon=%.4f".format(java.util.Locale.ROOT, it.lat, it.lon) }.orEmpty()
        val url = "$PHOTON?q=${URLEncoder.encode(text, "UTF-8")}&limit=$ROWS&lang=en$bias"
        val found = paced(url)?.let(::places) ?: return emptyList()
        synchronized(searches) { searches[key] = found }
        return found
    }

    private fun places(reply: JsonObject) = (reply["features"] as? JsonArray).orEmpty().mapNotNull { feature ->
        val f = feature as? JsonObject ?: return@mapNotNull null
        val at = (f["geometry"] as? JsonObject)?.get("coordinates") as? JsonArray ?: return@mapNotNull null
        val lon = at.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
        val lat = at.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
        val p = f["properties"] as? JsonObject ?: return@mapNotNull null
        fun word(key: String) = (p[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val street = listOfNotNull(word("housenumber"), word("street")).joinToString(" ").ifEmpty { null }
        val name = word("name") ?: street ?: return@mapNotNull null
        val detail = listOfNotNull(street.takeIf { it != name }, word("city") ?: word("county"), word("state"))
            .distinct().joinToString(", ")
        val id = listOfNotNull(word("osm_type"), word("osm_id")).joinToString("").ifEmpty { null }
        Place(tidy(name), detail, id = id?.let { "osm:$it" }, lat = lat, lon = lon)
    }.distinctBy { it.id ?: "${it.name}|${it.detail}" }

    /** Where [place] is: its own coordinates, or the first OSM match for its name. */
    suspend fun locate(place: Place, near: Point?): Place? {
        if (place.lat != null && place.lon != null) return place
        val text = listOf(place.name, place.detail).filter { it.isNotBlank() && it != "Custom destination" }.joinToString(", ")
        return suggest(text, near).firstOrNull()?.let { place.copy(lat = it.lat, lon = it.lon) }
    }

    /**
     * The route from [from] to [place], or null when the service could not give one. [avoid] is the turn a reroute
     * must not send the car back to.
     */
    suspend fun route(place: Place, from: TurnPilot.Origin, avoid: List<Pair<Double, Double>> = emptyList(),
                      fresh: Boolean = false): Valhalla.Found? {
        val to = locate(place, Point.at(from.lat, from.lon)) ?: return null
        val start = Point.at(from.lat, from.lon)
        val key = "${to.lat},${to.lon}@${Math.round(start.x / SPOT)},${Math.round(start.y / SPOT)}" +
            (from.heading?.let { "/$it" } ?: "")
        if (!fresh && avoid.isEmpty()) synchronized(routes) { routes[key] }?.let { return it }
        val body = Valhalla.request(from, TurnPilot.Destination(to.lat!!, to.lon!!, place.name), avoid)
        val reply = paced(server ?: VALHALLA, body) ?: return null
        val found = Valhalla.parse(reply) ?: run { failure = "No route found"; return null }
        if (avoid.isEmpty()) synchronized(routes) { routes[key] = found }
        return found
    }

    /** A route already fetched this session from here, facing this way, without asking again. */
    fun known(place: Place, from: Point, heading: Int?): Route? {
        val lat = place.lat ?: return null
        val key = "$lat,${place.lon}@${Math.round(from.x / SPOT)},${Math.round(from.y / SPOT)}" +
            (heading?.let { "/$it" } ?: "")
        return synchronized(routes) { routes[key] }?.route
    }
}
