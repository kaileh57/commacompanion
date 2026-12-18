package app.comma.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalFocusManager
import app.comma.CompanionApp
import app.comma.navigation.Lookup
import app.comma.navigation.realRoute
import app.comma.core.*
import app.comma.navigation.Navigation
import app.comma.navigation.Whereabouts
import app.comma.navigation.Maps
import app.comma.navigation.anchor
import kotlinx.coroutines.flow.collectLatest
import app.comma.navigation.carOrigin


@Stable
class Router {
    var page by mutableStateOf(Page.Home)
    var panel by mutableStateOf<Panel?>(null)
    var route by mutableStateOf("")
    var signal by mutableIntStateOf(0)
    var place by mutableStateOf(destinations.first())
    fun back() { page = if (page == Page.Review) Page.Drives else Page.Home }
    fun open(p: Panel) { panel = p }
    fun preview(p: Place) { place = p; open(Panel.Place) }
}

private val routerSaver = androidx.compose.runtime.saveable.listSaver<Router, Any>(
    save = { listOf(it.page.name, it.panel?.name.orEmpty(), it.route, it.signal,
        it.place.name, it.place.detail, it.place.variant, it.place.id.orEmpty()) },
    restore = { values -> Router().apply {
        page = Page.valueOf(values[0] as String)
        panel = Panel.entries.firstOrNull { it.name == values[1] }
        route = values[2] as String
        signal = values[3] as Int
        place = Place(values[4] as String, values[5] as String, values[6] as Int, (values[7] as String).ifEmpty { null })
    } }
)

@Composable
fun CompanionUi(app: CompanionApp, state: CompanionState, shared: Place?, consume: () -> Unit) {
    val nav = rememberSaveable(saver = routerSaver) { Router() }
    val snack = remember { SnackbarHostState() }
    val feedback = haptic()
    val picker = rememberDrivePicker()
    val focus = LocalFocusManager.current
    val trip = state.active
    var visibleTrip by remember { mutableStateOf(trip) }
    val flight = remember { Animatable(if (trip == null) 0f else 1f) }
    val reduced = LocalReduced.current
    var stageCenter by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val point = anchor(size.width, size.height)
    val drop = Offset(size.width * point.x, size.height * point.y) - stageCenter
    val reveal by animateFloatAsState(if (picker.open) 1f else 0f,
        if (reduced) tween(155) else spring(1f, 320f), label = "Destination picker")
    // Nothing is a destination until a row is picked, so half-typed text never fetches a route.
    val target = picker.setup.choice
    // The route starts where the phone is; a phone that will not say leaves the car in the demo city.
    // A paired comma routes from where the car itself is, read once each time the picker opens.
    val osm = state.current.ble
    RequestLocation(picker, osm)
    val carAt = carOrigin(picker.open, osm)
    val located = if (osm) carAt != null else Whereabouts.settled || !Maps.live
    val origin = carAt ?: Whereabouts.point ?: Maps.parked
    val lookup = if (target == null) Lookup.Idle
        else realRoute(target, picker.open && located && !state.driving, origin, osm)
    val preview = remember(target, lookup, origin) {
        // A paired comma never previews the demo route: without a real one there is no route to show.
        val route = (lookup as? Lookup.Found)?.route
        target?.takeIf { route != null || !osm }?.let { RoutePlan.of(it, route) } ?: RoutePlan.idle(origin)
    }
    // Until the phone has said where it is, the route on show is not the one that will be driven.
    SideEffect { picker.searching = lookup == Lookup.Searching || target != null && picker.open && !located }
    fun dismiss() {
        focus.clearFocus()
        picker.open = false
    }
    fun start(setup: DriveSetup) {
        val place = setup.choice
        if (place == null || !setup.ready(state) || picker.searching) return
        val route = (lookup as? Lookup.Found)?.route
        // A paired comma takes only the OSM route on show; without one there is nothing to send it.
        if (osm && route?.osrm == null) return app.message("No route for the car")
        focus.clearFocus()
        nav.panel = null
        nav.page = Page.Home
        picker.requesting = true
        val now = System.currentTimeMillis()
        // The car's reroutes go to where this route ends, never to a fresh guess at the name.
        app.edit { it.start(if (osm) place.endingAt(route) else place, now, route, if (osm) TurnPilot.newId(now) else null) }
    }
    /** A place picked outside the picker goes through it, so its real route is seen before the drive starts. */
    fun route(place: Place) {
        nav.panel = null
        nav.page = Page.Home
        picker.show()
        picker.setup = picker.setup.choose(place)
    }
    fun end() = app.endTrip()

    RequestDriveNotifications(picker, trip != null && flight.value == 1f)
    LaunchedEffect(shared) {
        if (shared != null) {
            if (!state.driving) {
                dismiss()
                nav.preview(shared)
            } else app.message("Drive active")
            consume()
        }
    }
    LaunchedEffect(app) { app.messages.collectLatest { snack.showSnackbar(it) } }
    LaunchedEffect(trip) {
        if (trip != null) {
            nav.panel = null
            nav.page = Page.Home
            visibleTrip = trip
        }
        var landed = flight.value >= NavDropInTransitionState.LANDING
        if (trip != null && !landed) feedback(if (android.os.Build.VERSION.SDK_INT >= 30)
            HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
        val target = if (trip == null) 0f else 1f
        // Leaving a drive starts from touchdown; the arrival ripple has nothing to rewind.
        val touchdown = NavDropInTransitionState.LANDING
        if (trip == null && flight.value > touchdown) flight.snapTo(touchdown)
        val length = if (reduced) 190 else NavDropInTransitionState.DURATION_MS
        val duration = (length * kotlin.math.abs(target - flight.value)).toInt()
        flight.animateTo(target, if (duration == 0) snap() else tween(duration, easing = LinearEasing)) {
            if (!landed && trip != null && value >= NavDropInTransitionState.LANDING) {
                landed = true
                feedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        if (trip == null) {
            if (visibleTrip != null) dismiss()
            visibleTrip = null
        } else dismiss()
    }

    // Back is easy to trigger by accident at the wheel, so it asks before it ends a drive.
    var leaving by remember(trip) { mutableStateOf(false) }
    BackHandler(nav.panel == null && (picker.open || trip != null || nav.page != Page.Home)) {
        when {
            trip != null -> leaving = !leaving
            picker.open -> dismiss()
            else -> nav.back()
        }
    }

    Box(Modifier.fillMaxSize().onSizeChanged { size = it }, contentAlignment = Alignment.TopCenter) {
        if (visibleTrip != null || picker.open || reveal > 0f) {
            Navigation(app, state, visibleTrip, preview, lookup != Lookup.Offline, picker.bounds, reveal,
                flight.value, drop, leaving, { leaving = false }, ::end)
        }
        val panelFraction by animateFloatAsState(if (nav.page != Page.Home) 1f else 0f,
            if (reduced) snap() else spring(.86f, 380f), label = "Garage depth")
        Box(Modifier.fillMaxSize().graphicsLayer {
            scaleX = 1 - panelFraction * .06f
            scaleY = scaleX
            alpha = when {
                flight.value >= 1f -> 0f
                reduced -> (1f - panelFraction) * (1f - flight.value)
                else -> 1f - panelFraction
            }
        }.then(if (visibleTrip != null || nav.page != Page.Home) Modifier.clearAndSetSemantics { } else Modifier)
            .zIndex(if (flight.value >= 1f) -1f else 0f)) {
            Home(state, flight.value, drop, { stageCenter = it }, picker, preview, reveal, ::dismiss,
                { id -> app.edit { it.select(id) } },
                { if (visibleTrip == null) nav.open(it) }, { if (visibleTrip == null) nav.page = it }) {
                if (picker.open) start(picker.setup) else picker.show()
            }
        }
        if (flight.isRunning) Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
        })
        if (visibleTrip == null) {
            Panels(app, state, nav, ::route)
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(Space.lg)) {
            Snackbar(containerColor = colors.raised, contentColor = colors.text) { Label(it.visuals.message) }
        }
    }
}
