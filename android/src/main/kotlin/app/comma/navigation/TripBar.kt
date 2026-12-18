package app.comma.navigation

import androidx.compose.ui.platform.LocalContext
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*
import kotlin.math.ceil

private const val FLING = 1300f

/**
 * The bar under the map. Pulled up, it lists every turn still ahead; pulled down while closed, it ends the
 * drive, as the End button does.
 */
@Composable
internal fun TripBar(app: CompanionApp, state: CompanionState, trip: Trip, g: Guidance, handoff: Handoff,
                     retry: () -> Unit, leaving: Boolean, keep: () -> Unit, end: () -> Unit, note: String?,
                     lifted: (Int) -> Unit) {
    var open by rememberSaveable(trip.started) { mutableStateOf(false) }
    var pull by remember { mutableFloatStateOf(0f) }
    val offset by animateFloatAsState(if (open) 0f else pull.coerceAtLeast(0f), spring(.75f, 550f), label = "Dismiss")
    val threshold = with(LocalDensity.current) { Space.button.toPx() }
    val reduced = LocalReduced.current
    Box(Modifier.fillMaxWidth().graphicsLayer { translationY = offset }
        .background(colors.bg, RoundedCornerShape(topStart = Space.xl, topEnd = Space.xl))
        .draggable(rememberDraggableState { pull += it }, Orientation.Vertical, enabled = !leaving,
            onDragStopped = { speed ->
                when {
                    open -> if (pull > threshold / 2 || speed > FLING) open = false
                    pull < -threshold / 2 || speed < -FLING -> open = !g.arrived
                    pull >= threshold || speed > FLING -> end()
                }
                pull = 0f
            })
        .navigationBarsPadding()) {
        AnimatedContent(leaving, transitionSpec = {
            (fadeIn(tween(150)) togetherWith fadeOut(tween(150))).using(
                SizeTransform(clip = false) { _, _ -> tween(if (reduced) 0 else 180) })
        }, contentAlignment = Alignment.BottomCenter, label = "Trip bar") { confirm ->
            if (confirm) EndPrompt(keep, end)
            else TripInformation(app, state, trip, g, handoff, note, retry, end, open && !g.arrived, lifted) {
                open = !open && !g.arrived
            }
        }
    }
}

@Composable
private fun TripInformation(app: CompanionApp, state: CompanionState, trip: Trip, g: Guidance, handoff: Handoff,
                            note: String?, retry: () -> Unit, end: () -> Unit, open: Boolean, lifted: (Int) -> Unit,
                            toggle: () -> Unit) {
    // The map keeps the car above the list for as long as the list is up.
    LaunchedEffect(open) { if (!open) lifted(0) }
    DisposableEffect(Unit) { onDispose { lifted(0) } }
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter)
        .padding(bottom = if (g.arrived) Space.gutter else Space.xs)) {
        Box(Modifier.fillMaxWidth().height(Space.gutter).clickable(null, null, role = Role.Button, onClick = toggle)
            .semantics { contentDescription = if (open) "Hide turns" else "Show turns" }
            .padding(top = Space.xs), Alignment.Center) {
            Box(Modifier.size(Space.xl, Space.xs).background(colors.pressed, CircleShape))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Column(Modifier.weight(1f)) {
                Label(if (g.arrived) trip.destination.name else duration(ceil(g.secondsLeft / 60.0).toInt() * 60),
                    Type.title, colors.ink)
                Label(if (g.arrived) "Destination" else
                    "${distance(g.remaining, state.metric)}  ·  ${date(arrival(trip, g), "h:mm a")}",
                    Type.detail, colors.muted)
                if (!g.arrived) HandoffLine(handoff, retry, note)
            }
            RoundButton(if (state.voice) R.drawable.ic_volume_2 else R.drawable.ic_volume_x,
                if (state.voice) "Mute" else "Unmute") { app.edit { it.copy(voice = !it.voice) } }
            Box(Modifier.height(Space.hit).press(action = end).background(colors.error.copy(.14f), CircleShape)
                .padding(horizontal = Space.gutter), Alignment.Center) { Label("End", Type.action, colors.error) }
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Turns(remember(trip, g.step, g.nextMeters) { trip.plan.ahead(g) }, trip.destination.name, state.metric,
                trip.carRoute != null, Modifier.onSizeChanged { if (open) lifted(it.height) })
        }
    }
}

/** When the car gets there: a demo drive keeps its own clock, a real car the time it has left. */
private fun arrival(trip: Trip, g: Guidance) =
    if (trip.carRoute == null) trip.started + trip.plan.durationMs else System.currentTimeMillis() + g.secondsLeft * 1000L

/** Every turn still ahead, nearest first, ending at the destination. */
@Composable
private fun Turns(steps: List<Step>, destination: String, metric: Boolean, osm: Boolean, modifier: Modifier) {
    val context = LocalContext.current
    LazyColumn(modifier.fillMaxWidth().heightIn(max = Space.row * 4).padding(top = Space.sm)) {
        itemsIndexed(steps) { i, step ->
            if (i > 0) Rule()
            Item(step.turn.icon, if (step.turn == Turn.Arrive) destination else step.road,
                distance(step.meters, metric), compact = true)
        }
        // A comma's route is OpenStreetMap data, credited under its turns with the place to correct it.
        if (osm) item {
            Rule()
            Item(R.drawable.ic_external_link, Osm.ATTRIBUTION, "Fix the map", compact = true) {
                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(FIX_THE_MAP)))
            }
        }
    }
}

/** The next turn, sized for the floating window the drive becomes when the driver leaves the app. */
@Composable
internal fun PipManeuver(g: Guidance, metric: Boolean, modifier: Modifier, ask: Notice? = null) {
    Row(modifier.fillMaxWidth().padding(Space.sm).background(colors.bg, RoundedCornerShape(Space.md))
        .padding(horizontal = Space.md, vertical = Space.sm),
        horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
        Glyph(g.turn.icon, colors.active, Space.gutter)
        Column(Modifier.weight(1f)) {
            Label(if (g.arrived) "Arrived" else distance(g.nextMeters, metric), Type.action)
            // The car's signal ask takes the road's place: in a small window it is the one thing to do, so only the
            // action shows, without the road it names.
            Label(ask?.text?.substringBefore(':') ?: g.road, Type.small, if (ask != null) colors.warn else colors.muted)
        }
    }
}
