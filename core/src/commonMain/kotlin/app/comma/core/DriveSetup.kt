package app.comma.core

import kotlinx.serialization.Serializable

enum class Source { Recent, Favorite, Nearby, Custom }

data class Suggestion(val place: Place, val source: Source)

private val gaps = Regex("\\s+")
fun tidy(text: String) = text.trim().replace(gaps, " ").take(DriveSetup.MAX_QUERY)

/** A destination with no known match. The variant selects one of the demo routes, stably per name. */
fun customPlace(text: String, detail: String = "Custom destination"): Place {
    val name = tidy(text)
    return Place(name, detail, name.lowercase().hashCode().mod(8))
}

/** Lower is better. Null means no match. Every typed word has to appear somewhere. */
private fun rank(place: Place, query: String, words: List<String>): Int? {
    val name = place.name.lowercase()
    val all = "$name ${place.detail.lowercase()}"
    return when {
        name.startsWith(query) -> 0
        words.all { w -> name.split(' ').any { it.startsWith(w) } } -> 1
        words.all(name::contains) -> 2
        words.all(all::contains) -> 3
        else -> null
    }
}

/**
 * Destinations for the picker and for Location & Nav, best first.
 * A blank query lists recent, favorite, then nearby places. A typed query always ends with the
 * text itself as a custom destination unless a place already carries that exact name.
 */
fun CompanionState.suggestions(query: String = "", limit: Int = 8): List<Suggestion> {
    val pool = (recent.map { Suggestion(it, Source.Recent) } +
        favorites.map { Suggestion(it, Source.Favorite) } +
        destinations.map { Suggestion(it, Source.Nearby) }).distinctBy { it.place }
    val text = tidy(query).lowercase()
    if (text.isEmpty()) return pool.take(limit)
    val words = text.split(' ')
    val matches = pool.mapNotNull { s -> rank(s.place, text, words)?.let { it to s } }
        .sortedBy { it.first }.map { it.second }
    if (matches.any { it.place.name.lowercase() == text }) return matches.take(limit)
    return (matches.take((limit - 1).coerceAtLeast(1)) + Suggestion(customPlace(query), Source.Custom)).take(limit)
}

/** Places already known stay on top. Places a map service found replace the typed-text fallback. */
fun List<Suggestion>.with(found: List<Place>, limit: Int): List<Suggestion> {
    if (found.isEmpty()) return take(limit)
    val known = filter { it.source != Source.Custom }.take(limit / 2)
    val fresh = found.filter { f -> known.none { it.place.name.equals(f.name, true) } }
    return (known + fresh.map { Suggestion(it, Source.Nearby) }).take(limit)
}

/**
 * The Start Drive picker. Transient and safe to save with the screen: the trip itself only
 * begins when [CompanionState.start] accepts the target.
 */
@Serializable
data class DriveSetup(val query: String = "", val choice: Place? = null) {
    fun type(text: String) = copy(query = text.take(MAX_QUERY), choice = null)
    fun choose(place: Place) = copy(query = place.name, choice = place)

    /** The place to preview and drive to: the tapped row, else the best match for the text. */
    fun target(state: CompanionState): Place = choice ?: state.suggestions(query, 1).first().place
    fun plan(state: CompanionState): RoutePlan = RoutePlan.forPlace(target(state))
    /** A drive can be set up: the car is not already on one and the device is not busy. */
    fun free(state: CompanionState) = !state.driving && state.current.job == null

    /** A drive can start: a place has been picked. Typed text alone is not a destination. */
    fun ready(state: CompanionState) = choice != null && free(state)

    companion object { const val MAX_QUERY = 72 }
}

fun CompanionState.start(setup: DriveSetup, now: Long) = start(setup.target(this), now)

/** Route extent in local meters, for fitting a preview camera. */
data class Bounds(val west: Double, val south: Double, val east: Double, val north: Double) {
    val center get() = Point((west + east) / 2, (south + north) / 2)
    /** True meters across, at the latitude of its middle. */
    val width get() = (east - west) * Point.stretch((south + north) / 2)
    val height get() = north - south
}

val RoutePlan.bounds get() = Bounds(points.minOf { it.x }, points.minOf { it.y },
    points.maxOf { it.x }, points.maxOf { it.y })

fun RoutePlan.arrival(now: Long) = now + durationMs
