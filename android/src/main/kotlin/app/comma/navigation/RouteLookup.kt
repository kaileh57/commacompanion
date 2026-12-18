package app.comma.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import app.comma.core.Place
import app.comma.core.Point
import app.comma.core.Route
import app.comma.core.TurnPilot

/** Where the search for a real route to the previewed place stands. */
internal sealed interface Lookup {
    /** Nothing asked: the picker is closed or the text is still being typed. */
    data object Idle : Lookup
    data object Searching : Lookup
    data class Found(val route: Route) : Lookup
    /** No key, no network, no such place, or the day's ceiling is reached: the simulated city takes over. */
    data object Offline : Lookup
}

@Composable
internal fun realRoute(place: Place, wanted: Boolean, origin: Point, osm: Boolean = false): Lookup {
    val live = Maps.live || osm
    val ready = if (!wanted || !live) null else if (osm) Osm.known(place, origin, carHeading()) else Maps.known(place, origin)
    val lookup by produceState(ready?.let(Lookup::Found) ?: Lookup.Idle, place, wanted, live, origin, osm) {
        value = when {
            !live -> Lookup.Offline
            !wanted -> Lookup.Idle
            ready != null -> Lookup.Found(ready)
            else -> {
                value = Lookup.Searching
                // A moving car's heading keeps the route from starting the wrong way up a road.
                val found = if (osm) Osm.route(place, TurnPilot.Origin(origin.lat, origin.lon, carHeading()))?.route
                    else Maps.route(place, origin)
                found?.let(Lookup::Found) ?: Lookup.Offline
            }
        }
    }
    return lookup
}
