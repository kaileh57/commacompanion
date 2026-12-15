package app.comma.navigation

import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import app.comma.core.*
import app.comma.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.*
import org.maplibre.android.style.layers.TransitionOptions

private const val FADE_MS = 300L

private class LibreStreets(val map: MapLibreMap, val style: Style, val layers: RouteLayers) : Streets {
    override fun show(pose: MapPose) {
        val w = pose.window
        map.cameraPosition = CameraPosition.Builder().target(LatLng(pose.lat, pose.lon)).bearing(pose.bearing)
            .tilt(pose.tilt).zoom(pose.zoom).padding(w.left.toDouble(), w.top.toDouble(),
                (map.width - w.right).toDouble(), (map.height - w.bottom).toDouble()).build()
    }
    override fun route(plan: RoutePlan) = layers.show(plan)
    override fun trail(driven: List<Point>) = layers.trail(driven)
    override fun locate(point: Point) = layers.locate(point)
}

/** The offline vector city. Every simulated route follows its street grid. */
@Composable
internal fun libreStreets(plan: RoutePlan, panel: Rect, overview: Boolean, driving: Boolean, modifier: Modifier): Streets? {
    val context = LocalContext.current
    val p = colors
    val density = LocalDensity.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var streets by remember { mutableStateOf<LibreStreets?>(null) }
    var surface by remember { mutableStateOf<MapView?>(null) }
    val ready by animateFloatAsState(if (streets == null) 0f else 1f, tween(150), label = "Streets")
    AndroidView(modifier = modifier.graphicsLayer { alpha = ready }, factory = { ctx ->
        MapLibre.getInstance(ctx)
        val options = MapLibreMapOptions.createFromAttributes(ctx)
            .textureMode(true).foregroundLoadColor(p.block.toArgb()).attributionEnabled(false)
            .logoEnabled(false).compassEnabled(false).scrollGesturesEnabled(false)
            .rotateGesturesEnabled(false).tiltGesturesEnabled(false).zoomGesturesEnabled(false)
            .doubleTapGesturesEnabled(false).quickZoomGesturesEnabled(false)
        MapView(ctx, options).apply {
            onCreate(null)
            getMapAsync { map = it }
            surface = this
        }
    }, onRelease = { it.onDestroy() })
    surface?.let { MapLifecycle(it, MapEvents(it::onStart, it::onResume, it::onPause, it::onStop)) }
    LaunchedEffect(map, p.block) {
        val m = map ?: return@LaunchedEffect
        streets = null
        val json = withContext(Dispatchers.Default) { cityStyle(p, plan) }
        withContext(Dispatchers.Main.immediate) {
            m.setStyle(Style.Builder().fromJson(json)) { style ->
                // Label fades keep the map redrawing off the display clock, which drops frames while it moves.
                style.transition = TransitionOptions(FADE_MS, 0, false)
                style.prepareDistricts(context, p)
                streets = LibreStreets(m, style, RouteLayers(style, p, plan))
            }
        }
    }
    val style = streets?.style
    LaunchedEffect(style, driving) {
        if (driving) style?.labelStreets(context, plan, p)
    }
    val gutter = with(density) { Space.gutter.toPx() }
    LaunchedEffect(style, panel, plan.points, overview, driving) {
        if (!panel.isEmpty && !driving) {
            kotlinx.coroutines.delay(90)
            style?.showDistricts(plan, panel, gutter, density.density)
        }
    }
    return streets
}
