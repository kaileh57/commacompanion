package app.comma.core

import kotlinx.serialization.Serializable
import kotlin.math.*

@Serializable
/** [id] is the map service's own name for a real place. Built-in and typed destinations have none. */
data class Place(val name: String, val detail: String, val variant: Int = 0, val id: String? = null,
                 /** Where it is, when a map service said. The car needs it; the demo city does not. */
                 val lat: Double? = null, val lon: Double? = null)

val destinations = listOf(
    Place("Ferry Building", "Embarcadero", 0),
    Place("Golden Gate Park", "Sunset District", 1),
    Place("Ocean Beach", "Great Highway", 2),
    Place("Mission Dolores", "16th Street", 3),
    Place("Twin Peaks", "Twin Peaks Blvd", 4),
    Place("Presidio", "Lincoln Blvd", 5),
    Place("Coit Tower", "Telegraph Hill", 6),
    Place("Oracle Park", "King Street", 7),
)

@Serializable
data class Trip(val vehicleId: String, val destination: Place, val started: Long, val route: Route? = null,
                val pace: Int = 1,
                /** The id of the route document on a paired comma. Null for a demo drive, which the clock moves. */
                val carRoute: String? = null) {
    val plan by lazy { RoutePlan.of(destination, route) }
    /** Time along the route. A demo drive may run ahead of the clock, so its whole length can be seen quickly. */
    fun elapsed(now: Long) = ((now - started) * pace).coerceIn(0, plan.durationMs)
    fun frame(now: Long) = plan.at(elapsed(now))
}

@Serializable
data class Drive(
    val id: String,
    val vehicleId: String,
    val title: String,
    val timestamp: Long,
    val meters: Int,
    val durationSec: Int,
    val engagement: Int,
    val preserve: Boolean = false,
    val bookmarks: List<Int> = emptyList(),
    val positionMs: Long = 0,
    /** Where the drive began. [title] is where it ended. */
    val origin: String = "",
    /** Anyone with the link can watch it. */
    val public: Boolean = false,
    /** The real streets it followed, when it followed any. */
    val route: Route? = null,
) {
    val ended get() = timestamp + durationSec * 1000L
    /** The path it took, built once: a playhead asks for a point on it every frame. */
    val plan by lazy { RoutePlan.of(destinations.firstOrNull { it.name == title } ?: customPlace(title), route) }
    /** What happened along it, built once: a list row and a playhead both ask every frame. */
    internal val recorded by lazy { record() }
}

data class Totals(val meters: Long, val drives: Int, val seconds: Long)

/** Drives that began in a span of time, either end open. */
fun List<Drive>.within(from: Long? = null, to: Long? = null) =
    filter { (from == null || it.timestamp >= from) && (to == null || it.timestamp <= to) }

fun seedDrives(now: Long) = Garage.demo.flatMapIndexed { index, v ->
    val distances = listOf(11200, 23860, 7110, 18324, 36985, 4960, 13724, 16412)
    destinations.indices.map { i ->
        val n = (index * 3 + i) % destinations.size
        Drive("${v.id}-$i", v.id, destinations[n].name,
            now - (i * 49_200L + 3400 + index * 112) * 1000, distances[n],
            distances[n] / 12, listOf(94, 82, 96, 87, 91, 68, 98, 88)[n],
            i == 2, if (i == 0) listOf(7400) else emptyList(), origin = destinations[(n + 3) % destinations.size].name)
    }
}

enum class Engagement { Engaged, Override, Disengaged, Alert }
data class Interval(val start: Float, val state: Engagement)
data class Sample(val mph: Int, val steering: Int, val state: Engagement)

// Normalized across the bundled camera excerpt. All lenses share a time base.
object Timeline {
    const val CLIP_MS = 16_000L
    val intervals = listOf(
        Interval(0f, Engagement.Engaged), Interval(.24f, Engagement.Override),
        Interval(.3f, Engagement.Engaged), Interval(.51f, Engagement.Alert),
        Interval(.55f, Engagement.Disengaged), Interval(.62f, Engagement.Engaged),
        Interval(.81f, Engagement.Disengaged), Interval(.85f, Engagement.Engaged)
    )
    fun sample(time: Long): Sample {
        val f = time.toFloat() / CLIP_MS
        return Sample((37 + sin(f * 9) * 6).roundToInt(), (sin(f * 16) * 8).roundToInt(),
            intervals.last { f.coerceAtLeast(0f) >= it.start }.state)
    }
    fun markers(drive: Drive) = drive.bookmarks + intervals.filter { it.state == Engagement.Disengaged }
        .map { (it.start * CLIP_MS).toInt() }
}

/** This place, pinned to where [route] ends when it has no coordinates of its own. */
fun Place.endingAt(route: Route?): Place {
    if (lat != null && lon != null) return this
    val end = route?.steps?.lastOrNull()?.let { decodeLine(it.line, it.precision).lastOrNull() } ?: return this
    return copy(lat = end.lat, lon = end.lon)
}
