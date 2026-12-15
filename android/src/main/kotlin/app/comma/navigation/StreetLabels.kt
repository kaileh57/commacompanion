package app.comma.navigation

import android.content.Context
import android.graphics.*
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import app.comma.core.Point
import app.comma.core.RoutePlan
import app.comma.core.bounds
import app.comma.ui.Palette
import app.comma.ui.Type
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.*
import org.maplibre.geojson.Point as GeoPoint

internal fun Point.toGeo() = GeoPoint.fromLngLat(lon, lat)

/** Local text sprites keep road labels independent of online glyph servers. */
private fun sprite(ctx: Context, name: String, p: Palette, destination: Boolean): Bitmap {
    val dm = ctx.resources.displayMetrics
    val scale = dm.density
    val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = Type.small.fontSize.value * scale
        textAlign = Paint.Align.CENTER
    }
    val w = (ink.measureText(name) + 24 * scale).toInt()
    val h = (32 * scale).toInt()
    return createBitmap(w, h).also { image ->
        image.density = dm.densityDpi
        val canvas = Canvas(image)
        val y = h / 2f - (ink.descent() + ink.ascent()) / 2
        if (destination) {
            ink.color = p.active.toArgb()
            canvas.drawRoundRect(0f, 0f, w.toFloat(), h.toFloat(), h / 2f, h / 2f, ink)
            ink.color = p.onActive.toArgb()
        } else {
            ink.color = p.block.toArgb()
            ink.style = Paint.Style.STROKE
            ink.strokeJoin = Paint.Join.ROUND
            ink.strokeWidth = scale * 3
            canvas.drawText(name, w / 2f, y, ink)
            ink.style = Paint.Style.FILL
            ink.color = p.muted.toArgb()
        }
        canvas.drawText(name, w / 2f, y, ink)
    }
}

internal fun Style.labelStreets(context: Context, plan: RoutePlan, palette: Palette) {
    val names = listOf("Bryant St", "Townsend St", "Howard St", "Market St", "Mission St",
        "Hayes St", "Grove St", "Fulton St", "McAllister St", "Turk St", "Eddy St", "Ellis St",
        "O’Farrell St", "Geary St", "Post St", "Sutter St", "Bush St", "Pine St", "California St")
    val routes = plan.points.zipWithNext().mapIndexedNotNull { i, (a, b) ->
        if (a.y == b.y) a.y.toInt() to plan.streets[i].replace("Street", "St") else null
    }.toMap()
    val features = (-5..26).flatMap { i ->
        val y = i * 160
        val name = routes[y] ?: names[(i + 1).mod(names.size)]
        val key = "street$i"
        addImage(key, sprite(context, name, palette, false))
        (-6..4).map { j ->
            val x = j * 480.0 + (if (i % 2 == 0) -152 else 152)
            val point = Point(x, y + 13.0).toGeo()
            Feature.fromGeometry(point).also { it.addStringProperty("name", key) }
        }
    }
    addSource(GeoJsonSource("labels", FeatureCollection.fromFeatures(features)))
    addLayer(SymbolLayer("names", "labels").withProperties(
        iconImage(get("name")), symbolPlacement(Property.SYMBOL_PLACEMENT_POINT),
        iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_VIEWPORT),
        iconPitchAlignment(Property.ICON_PITCH_ALIGNMENT_VIEWPORT), symbolSpacing(330f),
        iconOffset(arrayOf(0f, -8f)), iconPadding(32f), iconOpacity(appear)
    ).apply { minZoom = LABEL_ZOOM })
    addImage("end", sprite(context, plan.place.name.take(24), palette, true))
    addSource(GeoJsonSource("destination", plan.points.last().toGeo()))
    addLayer(SymbolLayer("endPin", "destination").withProperties(iconImage("end"),
        iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconOpacity(appear)
    ).apply { minZoom = LABEL_ZOOM })
}

private const val LABEL_ZOOM = 14.5f
private const val LABEL_FULL_ZOOM = 15.3f

// Labels fade in with the camera's zoom. A timed fade would keep the map redrawing off the display clock.
private val appear get() = interpolate(linear(), zoom(), stop(LABEL_ZOOM, 0f), stop(LABEL_FULL_ZOOM, 1f))

private val neighborhoods = mapOf(
        "Hayes Valley" to Point(-1180.0, 410.0), "SoMa" to Point(1570.0, 845.0),
        "Nob Hill" to Point(240.0, 2460.0), "North Beach" to Point(865.0, 3580.0),
        "Pacific Heights" to Point(-2020.0, 2130.0), "Mission" to Point(125.0, -1210.0),
        "Haight" to Point(-2970.0, 415.0), "Marina" to Point(-1690.0, 3610.0),
        "Potrero Hill" to Point(2010.0, -1100.0), "Richmond" to Point(-4550.0, 1940.0)
    )
internal fun Style.prepareDistricts(context: Context, palette: Palette) {
    neighborhoods.keys.forEach { addImage(it, sprite(context, it, palette, false)) }
    addSource(GeoJsonSource("districts", FeatureCollection.fromFeatures(emptyList())))
    addLayerBelow(SymbolLayer("neighborhoods", "districts").withProperties(
        iconImage(get("name")), iconOpacity(.8f), iconPadding(24f)
    ).apply { maxZoom = 14.25f }, "casing0")
}


// Keep type clear of the panel edges and the route, including very short preview panels.
internal fun Style.showDistricts(plan: RoutePlan, panel: androidx.compose.ui.geometry.Rect,
                                 gutter: Float, density: Float) {
    val bounds = plan.bounds
    val fit = minOf((panel.width - 2 * gutter) / bounds.width, (panel.height - 2 * gutter) / bounds.height)
    val labels = neighborhoods.mapNotNull { (name, point) ->
        val w = (name.length * 3.6 + 12) * density
        val h = 16 * density
        if (kotlin.math.abs(point.x - bounds.center.x) * fit + w > panel.width / 2 ||
            kotlin.math.abs(point.y - bounds.center.y) * fit + h > panel.height / 2) return@mapNotNull null
        val intersects = plan.points.zipWithNext().any { (a, b) ->
            val dx = point.x.coerceIn(minOf(a.x, b.x), maxOf(a.x, b.x)) - point.x
            val dy = point.y.coerceIn(minOf(a.y, b.y), maxOf(a.y, b.y)) - point.y
            kotlin.math.abs(dx) * fit < w && kotlin.math.abs(dy) * fit < h
        }
        if (intersects) null else Feature.fromGeometry(point.toGeo()).apply { addStringProperty("name", name) }
    }
    getSourceAs<GeoJsonSource>("districts")?.setGeoJson(FeatureCollection.fromFeatures(labels))
}
