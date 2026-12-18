package app.comma.navigation

import androidx.compose.runtime.*
import app.comma.core.*
import app.comma.link.CarLink

/** Farther than this from the demo city, its built-in places are of no use. */
private const val DEMO_CITY_METERS = 80_000.0
private const val MIN_SEARCH = 3
private const val TYPING_MS = 350L

/** True when the phone is somewhere the demo city's built-in places do not belong. */
internal val away: Boolean
    get() = nearby?.let { it.distance(Maps.parked) > DEMO_CITY_METERS } ?: false

/** Where to look for places: the phone's last fix, else the paired car's last known position. */
internal val nearby: Point?
    get() = Whereabouts.point ?: CarLink.pose.value?.takeIf { it.lat != 0.0 || it.lon != 0.0 }?.point

/** One row per place: two branches on the same street share a name and a detail, never an id. */
internal val Place.key get() = id ?: "$name|$detail|$variant"

/** Places worth listing here: away from the demo city, only the ones the driver found themself. */
internal fun List<Place>.nearHere(away: Boolean) = if (away) filter { it !in destinations } else this

/**
 * Matches for typed text. Saved and built-in places answer at once; real places arrive a moment after
 * typing pauses, and each such request is counted against the day's ceiling. [paused] asks for none.
 */
@Composable
internal fun placeSearch(state: CompanionState, query: String, session: String, rows: Int,
                         paused: Boolean = false): List<Suggestion> {
    val here = nearby
    val away = away
    val local = remember(state.recent, state.favorites, query, away, rows) {
        state.suggestions(query, limit = if (away) rows + destinations.size else rows)
            .filter { !away || it.place !in destinations && it.source != Source.Custom }.take(rows)
    }
    // A paired comma drives only OSM routes, so its places come from OSM too.
    val osm = state.current.ble
    val live = Maps.live || osm
    val found by produceState(emptyList<Place>(), query, paused, live, here, osm) {
        val text = tidy(query)
        if (!live || paused || text.length < MIN_SEARCH) {
            value = emptyList()
            return@produceState
        }
        kotlinx.coroutines.delay(TYPING_MS)
        value = if (osm) Osm.suggest(text, here) else Maps.suggest(text, session, here ?: Maps.parked)
    }
    return remember(local, found, rows) { local.with(found, rows).distinctBy { it.place.key } }
}
