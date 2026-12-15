package app.comma.navigation

import androidx.compose.ui.graphics.toArgb
import app.comma.core.Point
import app.comma.core.RoutePlan
import app.comma.ui.Palette
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.*
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.LineString

/** Two retained sources let a new selection fade in without clearing the map, streets or camera. */
internal class RouteLayers(private val style: Style, palette: Palette, first: RoutePlan) {
    private var points = first.points
    private var slot = 0
    private val position = GeoJsonSource("position", first.points.first().toGeo())

    init {
        for (i in 0..1) {
            val name = "destination$i"
            style.addSource(GeoJsonSource(name, points.last().toGeo()))
            val alpha = 1f - i
            style.addLayer(CircleLayer("finish$i", name).withProperties(
                circleColor(palette.bg.toArgb()), circleStrokeColor(palette.text.toArgb()),
                circleRadius(5f), circleStrokeWidth(3f), circleOpacity(alpha), circleStrokeOpacity(alpha)
            ).apply { maxZoom = 14.5f })
        }
        style.addSource(position)
        style.addLayer(CircleLayer("here", "position").withProperties(
            circleColor(palette.active.toArgb()), circleRadius(6f),
            circleStrokeWidth(3f), circleStrokeColor(palette.bg.toArgb())
        ).apply { maxZoom = 15.6f })
    }

    fun show(plan: RoutePlan) {
        if (plan.points == points) return
        points = plan.points
        // Before a destination is picked there is no line to draw, only the car's own dot.
        val drawn = !plan.idle
        slot = 1 - slot
        val line = LineString.fromLngLats(points.map { it.toGeo() })
        style.getSourceAs<GeoJsonSource>(routeId(slot))?.setGeoJson(line)
        style.getSourceAs<GeoJsonSource>("destination$slot")?.setGeoJson(points.last().toGeo())
        val transition = TransitionOptions(200, 0)
        for (i in 0..1) {
            val alpha = if (i == slot && drawn) 1f else 0f
            for (id in listOf("casing$i", "path$i")) {
                style.getLayerAs<LineLayer>(id)?.apply {
                    lineOpacityTransition = transition
                    setProperties(lineOpacity(alpha))
                }
            }
            style.getLayerAs<CircleLayer>("finish$i")?.apply {
                circleOpacityTransition = transition
                circleStrokeOpacityTransition = transition
                setProperties(circleOpacity(alpha), circleStrokeOpacity(alpha))
            }
        }
    }

    fun locate(point: Point) = position.setGeoJson(point.toGeo())

    fun trail(driven: List<Point>) {
        val line = if (driven.size < 2) driven + driven else driven
        style.getSourceAs<GeoJsonSource>(DRIVEN)?.setGeoJson(LineString.fromLngLats(line.map { it.toGeo() }))
    }
}
