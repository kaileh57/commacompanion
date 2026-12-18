package app.comma.navigation

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import app.comma.core.NavDropInTransitionState
import app.comma.core.Point
import app.comma.core.RoutePlan
import app.comma.ui.Palette
import app.comma.ui.Space
import app.comma.ui.colors
import com.google.android.gms.maps.*
import com.google.android.gms.maps.model.*

private const val OVERVIEW_ZOOM = 14.5
/** The car's dot stays until the camera is nearly on the car, where the heading icon takes over. */
private const val DOT_ZOOM = 15.6
private const val LOAD_MS = 6_000L
private val LOGO_CLEARANCE = Space.row * 3
private const val ROUTE_WIDTH = 11f
private const val CASING_WIDTH = 16f

private fun Point.place() = LatLng(lat, lon)

private class GoogleStreets(
    val map: GoogleMap, p: Palette, val density: Float, val view: MapView,
) : Streets {
    private fun line(color: Color, z: Float) = map.addPolyline(PolylineOptions().color(color.toArgb()).zIndex(z)
        .jointType(JointType.ROUND).startCap(RoundCap()).endCap(RoundCap()))
    private fun dot(fill: Color, ring: Color) = map.addMarker(MarkerOptions().position(LatLng(0.0, 0.0))
        .anchor(.5f, .5f).visible(false).icon(BitmapDescriptorFactory.fromBitmap(disc(fill, ring, density))))
    private val casing = line(p.bg, 1f)
    private val path = line(p.route, 2f)
    private val driven = line(p.driven, 3f)
    private val finish = dot(p.bg, p.text)
    private val here = dot(p.active, p.bg)
    private var window = androidx.compose.ui.geometry.Rect.Zero
    private var located = false
    private var routed = false

    override fun show(pose: MapPose) {
        if (pose.window != window) {
            window = pose.window
            // While following the car, equal space above and below keeps Google's logo clear of the trip bar.
            val clear = (LOGO_CLEARANCE.value * density * pose.tilt / NavDropInTransitionState.MAP_TILT).toInt()
            map.setPadding(window.left.toInt(), window.top.toInt() + clear,
                (view.width - window.right).toInt().coerceAtLeast(0),
                (view.height - window.bottom).toInt().coerceAtLeast(0) + clear)
        }
        // Google counts 256-pixel tiles, one zoom level above the 512-pixel count in a pose.
        map.moveCamera(CameraUpdateFactory.newCameraPosition(CameraPosition(LatLng(pose.lat, pose.lon),
            pose.zoom.toFloat() + 1, pose.tilt.toFloat(), pose.bearing.toFloat())))
        val far = pose.zoom < OVERVIEW_ZOOM
        val scale = density * (.4f + .6f * ((pose.zoom - 13) / 3).toFloat().coerceIn(0f, 1f))
        casing.width = CASING_WIDTH * scale
        path.width = ROUTE_WIDTH * scale
        driven.width = ROUTE_WIDTH * scale
        finish?.isVisible = far && routed
        here?.isVisible = pose.zoom < DOT_ZOOM && located
        // Google's map view does not reliably ask for a redraw after a camera move. Unasked, the window
        // only repaints when the app's own UI changes, and the map moves in 300 ms steps while driving.
        redraw(view)
    }

    override fun route(plan: RoutePlan) {
        // A simulated route follows no real street, so it is never drawn here.
        val points = if (plan.real) plan.points.map { it.place() } else emptyList()
        casing.points = points
        path.points = points
        routed = points.isNotEmpty()
        points.lastOrNull()?.let { finish?.position = it }
    }

    override fun trail(driven: List<Point>) { this.driven.points = driven.map { it.place() } }

    override fun locate(point: Point) {
        located = true
        here?.position = point.place()
    }
}

private fun redraw(view: View) {
    view.invalidate()
    if (view is ViewGroup) for (i in 0 until view.childCount) redraw(view.getChildAt(i))
}

private fun disc(fill: Color, ring: Color, density: Float): Bitmap {
    val r = Space.sm.value * density
    return createBitmap((2 * r).toInt(), (2 * r).toInt()).also {
        val canvas = Canvas(it)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(r, r, r, paint.apply { color = ring.toArgb() })
        canvas.drawCircle(r, r, r * .62f, paint.apply { color = fill.toArgb() })
    }
}

/** Google's streets, restyled to the app palette. Real places and routes may only be shown on this map. */
@Composable
internal fun googleStreets(modifier: Modifier): Streets? {
    val p = colors
    val density = LocalDensity.current.density
    var surface by remember { mutableStateOf<MapView?>(null) }
    var map by remember { mutableStateOf<GoogleMap?>(null) }
    var loaded by remember { mutableStateOf(false) }
    val ready by animateFloatAsState(if (loaded) 1f else 0f, tween(150), label = "Streets")
    AndroidView(modifier = modifier.graphicsLayer { alpha = ready }, factory = { ctx ->
        val options = GoogleMapOptions().compassEnabled(false).mapToolbarEnabled(false).zoomControlsEnabled(false)
            .rotateGesturesEnabled(false).scrollGesturesEnabled(false).tiltGesturesEnabled(false)
            .zoomGesturesEnabled(false).backgroundColor(p.block.toArgb())
        MapView(ctx, options).apply {
            onCreate(null)
            getMapAsync { map = it }
            surface = this
        }
    }, onRelease = { it.onDestroy() })
    surface?.let { MapLifecycle(it, MapEvents(it::onStart, it::onResume, it::onPause, it::onStop)) }
    val streets = remember(map, p) {
        map?.let { m ->
            m.clear()
            m.setMapStyle(MapStyleOptions(googleStyle(p)))
            m.isIndoorEnabled = false
            surface?.let { GoogleStreets(m, p, density, it) }
        }
    }
    LaunchedEffect(map) {
        map?.setOnMapLoadedCallback { loaded = true }
        // Without the Maps SDK enabled for the key, or without a network, the map never draws.
        kotlinx.coroutines.delay(LOAD_MS)
        if (!loaded) Maps.tiles = false
        // A trip already on a real route stays here; its line is still worth showing on empty streets.
        loaded = true
    }
    return streets
}
