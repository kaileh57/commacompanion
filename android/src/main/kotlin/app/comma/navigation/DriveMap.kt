package app.comma.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.comma.core.*
import app.comma.ui.*
import kotlin.math.*

/** How long the camera takes between the whole route and the car. */
internal const val OVERVIEW_MS = 800
private const val PREVIEW_MS = 210

@Composable
internal fun DriveMap(plan: RoutePlan, frame: Guidance, google: Boolean, panel: Rect, expansion: Float, overview: Boolean,
                      driving: Boolean, live: (() -> Guidance)? = null, lean: MutableFloatState? = null,
                      pace: Int = 1, raise: () -> Float = { 0f }, raised: Float = 0f) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current
    val reduced = LocalReduced.current
    var size by remember { mutableStateOf(IntSize.Zero) }
    val slot = Modifier.fillMaxSize().onSizeChanged { size = it }
    val streets = if (google) googleStreets(slot)
        else libreStreets(plan, panel, overview, driving, slot)
    // The last camera shown, so a change of view can glide from it.
    val shown = remember(streets) { arrayOfNulls<MapPose>(1) }
    fun put(pose: MapPose) {
        streets?.show(pose)
        shown[0] = pose
    }
    LaunchedEffect(streets, plan.points) { streets?.route(plan) }
    LaunchedEffect(streets, plan.points, frame.position) { streets?.trail(plan.driven(frame)) }
    val gutter = with(density) { Space.gutter.toPx() }
    val follow = live != null && !overview
    val latest by rememberUpdatedState(live)
    val spread by rememberUpdatedState(expansion)
    fun lean(g: Guidance) = lean?.let { angle ->
        onScreen(g.bearing - g.view).let { if (it != angle.floatValue) angle.floatValue = it }
    }
    LaunchedEffect(streets, size, panel, plan.points, follow, pace) {
        if (streets == null || !follow || size.width <= 0 || size.height <= 0) return@LaunchedEffect
        fun pose(g: Guidance) = poseFor(plan.bounds, g, panel, size, spread, false, density.density, gutter, raise())
        val from = shown[0]
        try {
            // Back from the whole route: the camera chases the car as it is now, lean included, so the
            // hand-over to following it is not a step.
            if (from != null && spread >= 1f && !reduced) glide(from, OVERVIEW_MS, {
                latest?.invoke()?.let { lean(it); pose(it) } ?: from
            }, ::put)
            followCar(lifecycle, pace, { latest?.invoke() }) {
                put(pose(it))
                // The icon keeps pointing along the road while the camera leans into a turn.
                lean(it)
            }
        } finally {
            lean?.floatValue = 0f
        }
    }
    // Before a drive the map shows where the car stands; during one, only the overview does.
    LaunchedEffect(streets, frame.position, overview, driving) {
        if (overview || !driving) streets?.locate(frame.position)
    }
    // The whole route looks the same wherever the car is, so the car moving on must not restart the glide to it.
    val standing = if (overview) null else frame.position
    LaunchedEffect(streets, size, standing, panel, plan.points, expansion, overview, raised) {
        if (streets == null || size.width <= 0 || size.height <= 0 || panel.isEmpty && !driving) return@LaunchedEffect
        if (follow) return@LaunchedEffect
        val pose = poseFor(plan.bounds, frame.level, panel, size, expansion, overview, density.density, gutter,
            if (overview) raised else 0f)
        val from = shown[0]
        if (reduced || from == null || expansion > 0f && expansion < 1f) put(pose)
        else glide(from, if (driving) OVERVIEW_MS else PREVIEW_MS, { pose }, ::put)
    }
}

/** A frame whose camera looks exactly where the car does: the flight, the preview and the overview. */
private val Guidance.level get() = copy(view = bearing)

/** A turn of [degrees] on the ground, as the tilted camera draws it, to the nearest half degree. */
private fun onScreen(degrees: Double): Float {
    val a = Math.toRadians((degrees + 540) % 360 - 180)
    val seen = Math.toDegrees(atan2(sin(a), cos(a) * cos(Math.toRadians(NavDropInTransitionState.MAP_TILT.toDouble()))))
    return (seen * 2).roundToInt() / 2f
}
