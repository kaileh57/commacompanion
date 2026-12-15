package app.comma.navigation

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.unit.IntSize
import app.comma.core.*
import kotlin.math.*

/**
 * A camera that either map engine can show. [zoom] counts 512-pixel tiles, and [window] is the part of
 * the view, in physical pixels, whose center the camera looks at.
 */
internal data class MapPose(
    val lat: Double, val lon: Double, val bearing: Double, val tilt: Double, val zoom: Double, val window: Rect,
) {
    fun lerp(to: MapPose, t: Double): MapPose {
        fun mix(a: Double, b: Double, by: Double = t) = a + (b - a) * by
        val swing = (to.bearing - bearing + 540) % 360 - 180
        val level = mix(zoom, to.zoom)
        // The center travels in step with the ground on show. Moved evenly instead, it would streak across
        // the screen while the camera is still close and crawl once it is far.
        val near = 2.0.pow(-zoom)
        val far = 2.0.pow(-to.zoom)
        val pan = if (abs(to.zoom - zoom) < SAME_ZOOM) t else (2.0.pow(-level) - near) / (far - near)
        return MapPose(mix(lat, to.lat, pan), mix(lon, to.lon, pan), bearing + swing * t, mix(tilt, to.tilt),
            level, lerp(window, to.window, t.toFloat()))
    }
}

private const val SAME_ZOOM = .01

/** Far enough out to hold a drive across a continent. */
private const val MIN_ZOOM = 2.0

/** Fit the actual window (in physical pixels), then move its padded center to the navigation anchor. */
internal fun poseFor(bounds: Bounds, frame: Guidance, panel: Rect, size: IntSize, expansion: Float,
                     overview: Boolean, density: Float, gutter: Float, raise: Float = 0f): MapPose {
    val width = size.width.toFloat()
    val height = size.height.toFloat()
    val wide = width > height
    val anchor = anchor(size.width, size.height)
    // [raise] is how far the trip bar has been pulled up over the map; the car moves up to stay in view.
    val target = Rect(width * (2 * anchor.x - 1), height * (2 * anchor.y - 1), width, height).translate(0f, -raise)
    val available = when {
        overview && wide -> Rect(width * .46f, gutter * 2, width, height - gutter * 4)
        overview -> Rect(0f, gutter * 7, width, height - gutter * 10 - raise)
        panel.isEmpty -> Rect(0f, 0f, width, height)
        else -> panel
    }
    val fit = min((available.width - 2 * gutter).coerceAtLeast(gutter) / bounds.width,
        (available.height - 2 * gutter).coerceAtLeast(gutter) / bounds.height)
    val metersPerPixel = 40_075_017 * cos(Math.toRadians(bounds.center.lat)) / 512
    val zoom = log2(fit * metersPerPixel / density).coerceIn(MIN_ZOOM, 14.35)
    val t = when {
        overview -> 0.0
        panel.isEmpty -> 1.0
        else -> expansion.toDouble()
    }
    val center = bounds.center.interpolate(frame.position, 1 - (1 - t).pow(3))
    return MapPose(center.lat, center.lon, frame.view * t, NavDropInTransitionState.MAP_TILT * t,
        zoom + (15.9 - zoom) * t, lerp(available, target, t.toFloat()))
}
