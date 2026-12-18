package app.comma.navigation

import android.content.Context
import android.content.pm.PackageManager
import app.comma.core.*
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.net.URL
import org.json.JSONObject

/** The two Google web services the picker uses. Every call here costs money past the monthly free use. */
internal object GoogleApi {
    private const val PLACES = "https://places.googleapis.com/v1/places:autocomplete"
    private const val ROUTES = "https://routes.googleapis.com/directions/v2:computeRoutes"
    private const val PLACE_FIELDS = "suggestions.placePrediction.placeId,suggestions.placePrediction.structuredFormat"
    // Asking for traffic, tolls or extra waypoints would move the request to a dearer price tier.
    private const val ROUTE_FIELDS = "routes.duration,routes.legs.steps.polyline.encodedPolyline," +
        "routes.legs.steps.navigationInstruction,routes.legs.steps.staticDuration"
    private const val NEARBY_METERS = 50_000
    private const val CONNECT_MS = 6_000
    private const val READ_MS = 8_000
    // "Take the ramp on the left onto US-101 S" names its road after "onto", not after the first "on".
    private val joints = listOf(" onto ", " toward ", " on ")

    /** This app's package and signing certificate's SHA-1, which a key restricted to Android apps is checked against. */
    @Volatile private var caller: Pair<String, String>? = null

    fun attach(context: Context) {
        caller = runCatching {
            val signers = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
                .signingInfo?.apkContentsSigners
            val cert = signers?.firstOrNull()?.toByteArray() ?: return@runCatching null
            context.packageName to MessageDigest.getInstance("SHA-1").digest(cert).joinToString("") { "%02X".format(it) }
        }.getOrNull()
    }

    private fun post(url: String, fields: String, body: JSONObject): JSONObject? = runCatching {
        val call = URL(url).openConnection() as HttpURLConnection
        try {
            call.requestMethod = "POST"
            call.connectTimeout = CONNECT_MS
            call.readTimeout = READ_MS
            call.doOutput = true
            call.setRequestProperty("Content-Type", "application/json")
            call.setRequestProperty("X-Goog-Api-Key", MapsKey.value)
            // A key restricted to this Android app is honoured on the web services only with these two.
            caller?.let { (pkg, cert) -> call.setRequestProperty("X-Android-Package", pkg); call.setRequestProperty("X-Android-Cert", cert) }
            call.setRequestProperty("X-Goog-FieldMask", fields)
            call.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = call.responseCode
            // Google answers a bad key with 400 API_KEY_INVALID, and a key without this API enabled with 403.
            val refused = code == HttpURLConnection.HTTP_FORBIDDEN || code == HttpURLConnection.HTTP_BAD_REQUEST &&
                call.errorStream?.bufferedReader()?.readText().orEmpty().contains("API_KEY")
            if (code == HttpURLConnection.HTTP_OK || refused) Maps.refused = refused
            if (code == HttpURLConnection.HTTP_OK) JSONObject(call.inputStream.bufferedReader().readText()) else null
        } finally {
            call.disconnect()
        }
    }.getOrNull()

    private fun Point.json() = JSONObject().put("latitude", lat).put("longitude", lon)

    /** Places matching the typed text, nearest the car first. Null when the service could not be reached. */
    fun suggest(text: String, session: String, origin: Point): List<Place>? {
        val near = JSONObject().put("circle", JSONObject().put("center", origin.json()).put("radius", NEARBY_METERS))
        val reply = post(PLACES, PLACE_FIELDS, JSONObject().put("input", text).put("sessionToken", session)
            .put("locationBias", near).put("origin", origin.json())) ?: return null
        val rows = reply.optJSONArray("suggestions") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val place = rows.getJSONObject(i).optJSONObject("placePrediction") ?: return@mapNotNull null
            val words = place.optJSONObject("structuredFormat") ?: return@mapNotNull null
            val name = words.optJSONObject("mainText")?.optString("text").orEmpty()
            val detail = words.optJSONObject("secondaryText")?.optString("text").orEmpty()
            val id = place.optString("placeId")
            if (name.isEmpty() || id.isEmpty()) null else Place(tidy(name), detail.removeSuffix(", USA"), id = id)
        }
    }

    /** The driving route from the car to a place, without live traffic. Null when there is none. */
    fun route(place: Place, origin: Point): Route? {
        val end = when {
            place.id != null -> JSONObject().put("placeId", place.id)
            place in destinations -> JSONObject().put("address", "${place.name}, San Francisco, CA")
            else -> JSONObject().put("address", place.name)
        }
        val reply = post(ROUTES, ROUTE_FIELDS, JSONObject()
            .put("origin", JSONObject().put("location", JSONObject().put("latLng", origin.json())))
            .put("destination", end).put("travelMode", "DRIVE").put("routingPreference", "TRAFFIC_UNAWARE")
            .put("languageCode", "en-US").put("units", "IMPERIAL")) ?: return null
        val found = reply.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val seconds = found.optString("duration").removeSuffix("s").toDoubleOrNull()?.toInt() ?: return null
        val legs = found.optJSONArray("legs") ?: return null
        val steps = (0 until legs.length()).flatMap { l ->
            val list = legs.getJSONObject(l).optJSONArray("steps") ?: return@flatMap emptyList()
            (0 until list.length()).mapNotNull { s -> step(list.getJSONObject(s)) }
        }
        return Route(steps, seconds).takeIf { steps.isNotEmpty() }
    }

    private fun step(json: JSONObject): RouteStep? {
        val line = json.optJSONObject("polyline")?.optString("encodedPolyline").orEmpty()
        if (line.isEmpty()) return null
        val cue = json.optJSONObject("navigationInstruction")
        val maneuver = cue?.optString("maneuver").orEmpty()
        val spoken = cue?.optString("instructions").orEmpty().lineSequence().firstOrNull().orEmpty().trim()
        val turn = when {
            "LEFT" in maneuver -> Turn.Left
            "RIGHT" in maneuver -> Turn.Right
            else -> Turn.Ahead
        }
        val road = joints.firstOrNull { it in spoken }?.let { spoken.substringAfter(it).removePrefix("the ") } ?: spoken
        val seconds = json.optString("staticDuration").removeSuffix("s").toDoubleOrNull() ?: 0.0
        return RouteStep(line, turn, tidy(road), spoken.ifEmpty { null }, seconds.toInt())
    }
}
