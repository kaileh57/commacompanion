package app.comma.navigation

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import app.comma.BuildConfig
import app.comma.core.*
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Real places and routes, when the build carries a Google Maps key. Everything is cached and counted:
 * a route is fetched once per place and kept on disk, and each day has a hard ceiling of requests,
 * after which the app carries on with what it already knows.
 */
internal object Maps {
    // At these ceilings a whole month stays inside Google's free monthly use for both services.
    private const val SEARCHES_A_DAY = 300
    private const val ROUTES_A_DAY = 60
    private const val DAY_MS = 86_400_000L
    private const val REMEMBERED = 64

    /**
     * True while Google's map can draw: the build carries a key, since the Maps SDK reads one only from the manifest,
     * and the map has not failed to load.
     */
    var tiles by mutableStateOf(BuildConfig.MAPS_TILES)

    /** True while place search and routes have a key, the driver's own or the build's. */
    var live by mutableStateOf(BuildConfig.MAPS_KEY.isNotEmpty())

    /** True once Google turned the key away, until another key is entered. */
    var refused by mutableStateOf(false)

    /** True when the driver entered a key on this phone. */
    var own by mutableStateOf(false)
        private set

    /**
     * Keeps the driver's own key, or forgets it with an empty [text]. False when [text] is not a Google key or the
     * Keystore could not seal it. The Keystore work runs off the main thread.
     */
    suspend fun useKey(text: String): Boolean {
        val kept = withContext(Dispatchers.Default) {
            runCatching { if (text.isEmpty()) { MapsKey.clear(); true } else MapsKey.save(text) }.getOrDefault(false)
        }
        if (!kept) return false
        live = MapsKey.value.isNotEmpty()
        own = MapsKey.own
        refused = false
        synchronized(searches) { searches.clear() }
        return true
    }

    /** The simulated car is parked here, until the phone says where it really is. */
    val parked = Point(0.0, 0.0)
    /** Starts this close together share one saved route. */
    private const val SPOT = 50.0
    private var folder: File? = null
    private var counts: SharedPreferences? = null
    private val routes = HashMap<String, Route>()
    private val searches = object : LinkedHashMap<String, List<Place>>(REMEMBERED, .75f, true) {
        override fun removeEldestEntry(eldest: Map.Entry<String, List<Place>>) = size > REMEMBERED
    }

    fun attach(context: Context) {
        folder = File(context.filesDir, "routes").apply { mkdirs() }
        counts = context.getSharedPreferences("maps-use", Context.MODE_PRIVATE)
        MapsKey.attach(context)
        GoogleApi.attach(context)
        live = MapsKey.value.isNotEmpty()
        own = MapsKey.own
    }

    private fun key(place: Place, origin: Point): String {
        val end = place.id ?: "${place.name}|${place.detail}".lowercase()
        return if (origin == parked) end else "$end@${Math.round(origin.x / SPOT)},${Math.round(origin.y / SPOT)}"
    }

    private fun file(place: Place, origin: Point) = folder?.let { dir ->
        val name = MessageDigest.getInstance("SHA-1").digest(key(place, origin).toByteArray())
            .joinToString("") { "%02x".format(it) }
        File(dir, "$name.json")
    }

    /** Counts one request against today's ceiling. False once the ceiling is reached. */
    @Synchronized private fun spend(kind: String, ceiling: Int): Boolean {
        val store = counts ?: return false
        val today = System.currentTimeMillis() / DAY_MS
        val used = if (store.getLong("day", 0) == today) store.getInt(kind, 0) else 0
        if (used >= ceiling) return false
        store.edit {
            if (store.getLong("day", 0) != today) clear().putLong("day", today)
            putInt(kind, used + 1)
        }
        return true
    }

    /** A route already fetched in this run, without touching the disk or the network. */
    fun known(place: Place, origin: Point): Route? = synchronized(routes) { routes[key(place, origin)] }

    suspend fun route(place: Place, origin: Point): Route? = known(place, origin) ?: withContext(Dispatchers.IO) {
        val saved = file(place, origin)
        val kept = saved?.takeIf { it.exists() }?.let { RouteCodec.decode(it.readText()) }
        // A route saved before its stretches were timed is fetched once more, and kept if that fails.
        val route = kept?.takeIf { old -> old.steps.any { it.seconds > 0 } }
            ?: (if (spend("routes", ROUTES_A_DAY)) GoogleApi.route(place, origin)?.also { fresh ->
                runCatching { saved?.writeText(RouteCodec.encode(fresh)) }
            } else null)
            ?: kept
        route?.also { synchronized(routes) { routes[key(place, origin)] = it } }
    }

    suspend fun suggest(text: String, session: String, origin: Point): List<Place> {
        val query = if (origin == parked) text.lowercase()
            else "${text.lowercase()}@${Math.round(origin.x / SPOT)},${Math.round(origin.y / SPOT)}"
        synchronized(searches) { searches[query] }?.let { return it }
        return withContext(Dispatchers.IO) {
            if (!spend("searches", SEARCHES_A_DAY)) return@withContext emptyList()
            GoogleApi.suggest(text, session, origin)?.also { synchronized(searches) { searches[query] = it } }.orEmpty()
        }
    }
}
