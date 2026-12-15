package app.comma.drives

import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.graphics.createBitmap
import app.comma.core.Point
import app.comma.navigation.MapEvents
import app.comma.navigation.MapLifecycle
import app.comma.navigation.googleStyle
import app.comma.ui.Palette
import app.comma.ui.Space
import com.google.android.gms.maps.*
import com.google.android.gms.maps.model.*

/** A recorded real route always stays on the real map, even if connectivity has changed. */
@Composable
internal fun recordedStreets(path: List<Point>, p: Palette, modifier: Modifier): ReviewCamera? {
    val density = LocalDensity.current
    val line = with(density) { Space.xs.toPx() }
    val size = with(density) { Space.gutter.roundToPx() }
    var surface by remember { mutableStateOf<MapView?>(null) }
    var camera by remember { mutableStateOf<ReviewCamera?>(null) }
    val ready = animateFloatAsState(if (camera == null) 0f else 1f, tween(150), label = "Map loaded")
    AndroidView(modifier = modifier.graphicsLayer { alpha = ready.value }, factory = { ctx ->
        val options = GoogleMapOptions().zoomControlsEnabled(false).compassEnabled(false)
            .tiltGesturesEnabled(false).rotateGesturesEnabled(false).mapToolbarEnabled(false)
        MapView(ctx, options).apply {
            onCreate(null)
            surface = this
            getMapAsync { map ->
                map.setMapStyle(MapStyleOptions(googleStyle(p)))
                val points = path.map { LatLng(it.lat, it.lon) }
                map.moveCamera(CameraUpdateFactory.newLatLngZoom(points.first(), REVIEW_ZOOM.toFloat()))
                map.addPolyline(PolylineOptions().addAll(points).width(line).color(p.muted.toArgb())
                    .jointType(JointType.ROUND).startCap(RoundCap()).endCap(RoundCap()))
                val image = createBitmap(size, size)
                val canvas = Canvas(image)
                val ink = Paint(Paint.ANTI_ALIAS_FLAG)
                val center = size / 2f
                ink.color = p.bg.toArgb()
                canvas.drawCircle(center, center, size * .375f, ink)
                ink.color = p.text.toArgb()
                canvas.drawCircle(center, center, size * .25f, ink)
                val dot = map.addMarker(MarkerOptions().position(points.first()).anchor(.5f, .5f)
                    .icon(BitmapDescriptorFactory.fromBitmap(image)))
                map.setOnMarkerClickListener { true }
                camera = ReviewCamera { point, follow ->
                    val next = LatLng(point.lat, point.lon)
                    dot?.position = next
                    if (follow) map.moveCamera(CameraUpdateFactory.newLatLng(next))
                }
            }
        }
    }, onRelease = { it.onDestroy() })
    surface?.let { MapLifecycle(it, MapEvents(it::onStart, it::onResume, it::onPause, it::onStop)) }
    return camera
}
