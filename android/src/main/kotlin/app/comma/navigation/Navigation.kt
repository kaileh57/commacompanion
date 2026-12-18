package app.comma.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*
import app.comma.link.CarLink
import app.comma.link.CarRide

private const val PUCK_MS = 150
/** The heading icon in a floating window, against its size on the full screen. */
private const val PIP_PUCK = .6f
/** The most of the screen's height the car gives up to an open list of turns. */
private const val RAISE_MOST = .3f

internal fun anchor(width: Int, height: Int) =
    if (width > height) Offset(.725f, .61f) else Offset(.5f, .68f)

private class MapWindow(private val panel: Rect, private val expansion: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val rect = lerp(panel, Rect(Offset.Zero, size), expansion)
        val r = with(density) { Space.gutter.toPx() * (1f - expansion) }
        return Outline.Rounded(RoundRect(rect, CornerRadius(r, r)))
    }
}

@Composable
internal fun Navigation(app: CompanionApp, state: CompanionState, trip: Trip?, preview: RoutePlan,
                        mapped: Boolean, panel: Rect,
                        reveal: Float, progress: Float, distance: Offset,
                        leaving: Boolean, keep: () -> Unit, end: () -> Unit) {
    val reduced = LocalReduced.current
    val plan = remember(trip, preview) { trip?.plan ?: preview }
    val drop = NavDropInTransitionState(progress)
    val hasPanel = !panel.isEmpty && (reveal > 0f || progress > 0f)
    val expanded = if (reduced && trip != null) 1f else drop.expansion
    var resumed by remember { mutableStateOf(false) }
    val view = LocalView.current
    if (trip != null) {
        LifecycleResumeEffect(trip) {
            resumed = true
            // A drive is read at a glance, so the screen stays awake until it ends.
            view.keepScreenOn = true
            app.attachGuidance()
            onPauseOrDispose { resumed = false; view.keepScreenOn = false; app.detachGuidance() }
        }
    }
    // A floating window is paused but still read, so its turn banner keeps ticking.
    val pip = LocalPip.current
    val now = if (resumed || pip) nowMillis(300) else System.currentTimeMillis()
    val g = trip?.let { CarRide.frame(it, now) } ?: plan.at(0L)
    var overview by remember(trip) { mutableStateOf(false) }
    // A trip on a paired comma shows the car's own readings; a demo trip acts them out.
    val ride = trip?.takeIf { it.carRoute != null }?.let { carRide(it) }
    val car = if (ride != null) ride.car else if (trip == null) DemoCar.parked(state.current) else DemoCar.riding(state.current, g)
    // The destination goes to the car while the flight plays; nothing waits for it.
    var sent by rememberSaveable(trip?.started) { mutableLongStateOf(trip?.started ?: 0L) }
    // When the route first asked for the lane it wants now; an unanswered request goes quiet.
    val need = if (ride != null || trip == null || g.arrived) null else DemoCar.need(g)
    val asked = remember(trip, g.step, need) { System.currentTimeMillis() }
    val live = remember(trip, plan) { trip?.let { t -> { CarRide.frame(t, System.currentTimeMillis()) } } }
    val awake = state.active != null && (reduced || progress >= NavDropInTransitionState.LANDING)
    LaunchedEffect(g.step, g.arrived, state.voice, awake, resumed) {
        if (awake && resumed && trip != null) app.voice.update(trip, g, state.voice)
    }
    // How far the car's heading sits off the camera's while the map leans into a turn, in screen degrees.
    val lean = remember(trip) { mutableFloatStateOf(0f) }
    // How tall the list of turns stands over the resting trip bar, in pixels.
    var lifted by remember(trip) { mutableIntStateOf(0) }
    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer {
        alpha = when {
            reduced && trip != null -> progress
            hasPanel -> maxOf(reveal, drop.lift)
            else -> drop.lift
        }
    }) {
        val wide = maxWidth > maxHeight
        val compact = wide || maxHeight < 620.dp
        val point = anchor(constraints.maxWidth, constraints.maxHeight)
        val controls = if (wide) Modifier.fillMaxWidth(.46f) else Modifier.widthIn(max = Space.maxWidth).fillMaxWidth()
        val mask = if (hasPanel && expanded < 1f) MapWindow(panel, expanded) else RectangleShape
        // The car moves up with the trip bar, but never as far as the turn banner.
        val raised = if (wide || pip) 0f else minOf(lifted.toFloat(), constraints.maxHeight * RAISE_MOST)
        val raise by animateFloatAsState(raised, if (reduced) snap() else spring(.9f, 400f), label = "Raise")
        Box(Modifier.fillMaxSize().graphicsLayer {
            clip = mask != RectangleShape
            shape = mask
        }.background(colors.block)) {
            // A real route only ever goes on Google's streets, even when they cannot load.
            val google = if (trip == null) Maps.tiles && mapped else plan.real
            DriveMap(plan, g, google, panel, expanded, overview && !pip, trip != null, live, lean, trip?.pace ?: 1,
                { raise }, raised)
        }
        if (trip == null) return@BoxWithConstraints
        val pose = if (reduced) NavDropInTransitionState(1f) else drop
        // The icon stands where the camera will end, so it only appears as the camera arrives there.
        val centered by animateFloatAsState(if (overview) 0f else 1f, when {
            overview || reduced -> tween(PUCK_MS)
            else -> tween(PUCK_MS, OVERVIEW_MS - PUCK_MS)
        }, label = "Recenter")
        HeadingPuck(pose, centered, Modifier.align(Alignment.Center)
            .offset(x = maxWidth * (point.x - .5f), y = maxHeight * (point.y - .5f))
            .graphicsLayer {
                translationY = -distance.y * (1f - pose.descent) - raise
                translationX = -distance.x * (1f - pose.descent)
                rotationZ = lean.floatValue
                scaleX = if (pip) PIP_PUCK else 1f
                scaleY = scaleX
            }, arriving = state.driving)
        if (pip) {
            // Floating over another app there is nothing to touch: the map and the next turn are the whole view.
            if (awake) PipManeuver(g, state.metric, Modifier.align(Alignment.TopCenter), ride?.notice?.takeIf { it.tone == NoticeTone.Ask })
            return@BoxWithConstraints
        }
        AnimatedVisibility(awake, Modifier.align(if (wide) Alignment.TopStart else Alignment.TopCenter)
            .statusBarsPadding().displayCutoutPadding().then(controls).padding(Space.lg),
            enter = if (reduced) fadeIn() else slideInVertically(spring(.78f, 440f)) { -it } + fadeIn(),
            exit = if (reduced) fadeOut() else slideOutVertically { -it } + fadeOut()) {
            Column(Modifier.background(colors.bg, RoundedCornerShape(Space.gutter))) {
                Maneuver(g, state.metric, compact)
                LaneBanner(if (ride != null) ride.lane else lanePrompt(need, car!!, (now - asked) * trip.pace))
                NoticeBanner(ride?.notice)
            }
        }
        EndScrim(leaving && awake, keep)
        AnimatedVisibility(awake, Modifier.align(if (wide) Alignment.BottomStart else Alignment.BottomCenter)
            .displayCutoutPadding().then(controls),
            enter = if (reduced) fadeIn() else slideInVertically(spring(.8f, 410f)) { it } + fadeIn(),
            exit = if (reduced) fadeOut() else slideOutVertically { it } + fadeOut()) {
            Column {
                if (!wide) AnimatedVisibility(!leaving, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
                    MapControls(car, state.metric, overview) { overview = !overview }
                }
                TripBar(app, state, trip, g, ride?.handoff ?: handoff(state.current, now - sent),
                    if (ride != null) CarLink::retry else { { sent = System.currentTimeMillis() } },
                    leaving, keep, end, ride?.note) { lifted = it }
            }
        }
        if (wide) AnimatedVisibility(awake && !leaving, Modifier.align(Alignment.BottomEnd).navigationBarsPadding()
            .displayCutoutPadding().fillMaxWidth(.5f), enter = fadeIn(), exit = fadeOut()) {
            MapControls(car, state.metric, overview) { overview = !overview }
        }
    }
}

@Composable
private fun MapControls(car: CarLive?, metric: Boolean, overview: Boolean, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(Space.lg), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        if (car != null) RideStatus(car, metric, Modifier.weight(1f, fill = false)) else Spacer(Modifier.weight(1f))
        Spacer(Modifier.width(Space.sm))
        RoundButton(if (overview) R.drawable.ic_locate_fixed else R.drawable.ic_route,
            if (overview) "Recenter" else "Overview", active = overview, onClick = toggle)
    }
}
