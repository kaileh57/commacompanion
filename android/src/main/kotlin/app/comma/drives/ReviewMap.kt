package app.comma.drives

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.viewinterop.AndroidView
import app.comma.core.*
import app.comma.navigation.*
import app.comma.ui.*
import kotlinx.coroutines.*
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.*
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.layers.TransitionOptions
import org.maplibre.android.style.sources.GeoJsonSource

internal fun interface ReviewCamera {
    fun place(point: Point, follow: Boolean)
}

private const val FOLLOW_DELAY = 5_000L
internal const val REVIEW_ZOOM = 15.0

@Composable
internal fun ReviewMap(drive: Drive, replay: Replay) {
    var touched by remember { mutableStateOf(false) }
    var following by remember { mutableStateOf(true) }
    val p = colors.let { it.copy(park = it.raised, water = it.bg, route = it.muted) }
    val modifier = Modifier.fillMaxSize().semantics { contentDescription = "Drive path" }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                touched = true
                following = false
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
                touched = false
            }
        }
    val camera = if (drive.pathIsReal) recordedStreets(drive.path, p, modifier)
        else recordedCity(remember(drive.id) { drive.plan }, p, modifier)
    LaunchedEffect(touched) {
        if (!touched && !following) {
            delay(FOLLOW_DELAY)
            following = true
        }
    }
    LaunchedEffect(camera, following, drive.id) {
        if (camera == null) return@LaunchedEffect
        withContext(Dispatchers.Main.immediate) {
            snapshotFlow { replay.time }.collect { ms ->
                camera.place(drive.pointAt(ms.toFloat() / drive.durationMs.coerceAtLeast(1L)), following)
            }
        }
    }
}

@Composable
private fun recordedCity(plan: RoutePlan, p: Palette, modifier: Modifier): ReviewCamera? {
    val context = LocalContext.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var surface by remember { mutableStateOf<MapView?>(null) }
    var camera by remember { mutableStateOf<ReviewCamera?>(null) }
    val ready = animateFloatAsState(if (camera == null) 0f else 1f, tween(150), label = "Map loaded")
    AndroidView(modifier = modifier.graphicsLayer { alpha = ready.value }, factory = { ctx ->
        MapLibre.getInstance(ctx)
        val options = MapLibreMapOptions.createFromAttributes(ctx).textureMode(true)
            .foregroundLoadColor(p.block.toArgb()).attributionEnabled(false).logoEnabled(false)
            .compassEnabled(false).rotateGesturesEnabled(false).tiltGesturesEnabled(false)
        MapView(ctx, options).apply {
            onCreate(null)
            getMapAsync { map = it }
            surface = this
        }
    }, onRelease = { it.onDestroy() })
    surface?.let { MapLifecycle(it, MapEvents(it::onStart, it::onResume, it::onPause, it::onStop)) }
    LaunchedEffect(map, plan, p.block) {
        val city = map ?: return@LaunchedEffect
        val origin = plan.points.first()
        val json = withContext(Dispatchers.Default) { cityStyle(p, plan) }
        withContext(Dispatchers.Main.immediate) {
            city.cameraPosition = CameraPosition.Builder().target(LatLng(origin.lat, origin.lon)).zoom(REVIEW_ZOOM).build()
            city.setStyle(Style.Builder().fromJson(json)) { style ->
                style.transition = TransitionOptions(0, 0, false)
                style.labelStreets(context, plan, p)
                style.removeLayer("endPin")
                val dot = GeoJsonSource("playhead", origin.toGeo())
                style.addSource(dot)
                style.addLayer(CircleLayer("playheadDot", "playhead").withProperties(
                    circleColor(p.text.toArgb()), circleRadius(6f), circleStrokeColor(p.bg.toArgb()), circleStrokeWidth(3f)
                ))
                camera = ReviewCamera { point, follow ->
                    dot.setGeoJson(point.toGeo())
                    if (follow) city.cameraPosition = CameraPosition.Builder(city.cameraPosition)
                        .target(LatLng(point.lat, point.lon)).build()
                }
            }
        }
    }
    return camera
}
