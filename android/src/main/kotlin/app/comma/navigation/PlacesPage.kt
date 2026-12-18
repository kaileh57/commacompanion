package app.comma.navigation

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*
import java.util.Locale
import kotlin.math.abs

private const val ROWS = 8

@Composable
fun PlacesPage(state: CompanionState, app: CompanionApp, nav: Router) {
    var query by rememberSaveable { mutableStateOf("") }
    val session = remember { java.util.UUID.randomUUID().toString() }
    val result = placeSearch(state, query, session, ROWS)
    val context = LocalContext.current
    // This page never asks for the phone's location; it only uses what the driver already allowed.
    LaunchedEffect(Unit) { if ((Maps.live || state.current.ble) && Whereabouts.allowed(context)) Whereabouts.find(context) }
    val away = away
    val parked = Whereabouts.point ?: Maps.parked
    Column(Modifier.fillMaxSize().padding(horizontal = Space.gutter)) {
        Entry(query, "Search destination") { query = it }
        LazyColumn(contentPadding = PaddingValues(bottom = Space.xl)) {
            if (query.isBlank()) {
                item {
                    Section("Last location")
                    Item(R.drawable.ic_locate_fixed, state.current.name, parked.coordinates())
                }
                val favorites = state.favorites.nearHere(away)
                if (favorites.isNotEmpty()) {
                    item { Section("Favorites") }
                    places(favorites, nav)
                }
                val recent = (state.recent - state.favorites.toSet()).nearHere(away)
                if (recent.isNotEmpty()) {
                    item { Section("Recent") }
                    places(recent, nav)
                }
                if (!away) {
                    item { Section("Nearby") }
                    places(destinations - (state.recent + state.favorites).toSet(), nav)
                }
            } else {
                item { Spacer(Modifier.height(Space.sm)) }
                items(result, key = { it.place.key }) { suggestion ->
                    val place = suggestion.place
                    Item(suggestion.source.icon, place.name, place.detail) { nav.preview(place) }
                    Rule()
                }
            }
            item {
                Section("Navigation")
                Toggle(R.drawable.ic_volume_2, "Voice guidance", state.voice, "System audio") { enabled ->
                    app.edit { it.copy(voice = enabled) }
                }
                Item(R.drawable.ic_map, "Map", if (Maps.tiles) "Google Maps" else "Offline city")
                MapsKeyRow()
                if (state.current.ble) RoutingServer(state, app)
            }
        }
    }
}

private fun Point.coordinates(): String {
    fun part(value: Double, plus: Char, minus: Char) =
        String.format(Locale.US, "%.4f° %c", abs(value), if (value < 0) minus else plus)
    return "${part(lat, 'N', 'S')} · ${part(lon, 'E', 'W')}"
}

private fun LazyListScope.places(list: List<Place>, nav: Router) {
    items(list.distinctBy { it.key }, key = { it.key }) { place ->
        Column(Modifier.animateItem()) {
            Item(R.drawable.ic_map_pin, place.name, place.detail) { nav.preview(place) }
            Rule()
        }
    }
}

@Composable
fun PlaceDetail(place: Place, state: CompanionState, app: CompanionApp, start: (Place) -> Unit) {
    val saved = place in state.favorites
    val plan = remember(place) { RoutePlan.forPlace(place) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(place.name, Type.title)
            Label(place.detail, Type.detail, colors.muted)
        }
        RoundButton(if (saved) R.drawable.ic_star_off else R.drawable.ic_star,
            if (saved) "Remove favorite" else "Save favorite", active = saved) {
            app.edit { it.toggleFavorite(place) }
        }
    }
    Spacer(Modifier.height(Space.lg))
    // The real route is fetched and shown by the picker; only the offline city has one to show here.
    if (!Maps.live && !state.current.ble) {
        Item(R.drawable.ic_route, "Demo route",
            "${distance(plan.meters, state.metric)} · ${duration(((plan.durationMs + 59_999) / 60_000).toInt() * 60)}")
        Spacer(Modifier.height(Space.lg))
    }
    ActionButton(if (state.current.job == null) "Drive To" else "Device busy",
        icon = R.drawable.ic_navigation, enabled = state.current.job == null) { start(place) }
}
