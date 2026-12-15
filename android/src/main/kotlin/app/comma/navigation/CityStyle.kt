package app.comma.navigation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import app.comma.core.*
import app.comma.ui.Palette

private fun Color.css() = "#" + toArgb().toUInt().toString(16).takeLast(6)
private fun Point.coords() = "[$lon,$lat]"
private fun List<Point>.line() = joinToString(",", "[", "]") { it.coords() }

internal fun routeId(slot: Int) = if (slot == 0) "route" else "routeAlternate"
internal const val DRIVEN = "routeDriven"
internal val Palette.driven get() = lerp(muted, block, .3f)

/** A small, entirely offline vector city. All simulated routes follow this street grid. */
internal fun cityStyle(p: Palette, plan: RoutePlan): String {
    val sources = mutableListOf<String>()
    val layers = mutableListOf("""{"id":"land","type":"background","paint":{"background-color":"${p.block.css()}"}}""")
    fun source(name: String, type: String, data: String) {
        sources.add(""""$name":{"type":"geojson","data":{"type":"Feature","properties":{},"geometry":{"type":"$type","coordinates":$data}}}""")
    }
    fun areas(name: String, color: Color, polygons: List<List<Point>>) {
        source(name, "MultiPolygon", polygons.joinToString(",", "[", "]") { "[${(it + it.first()).line()}]" })
        layers.add("""{"id":"$name","source":"$name","type":"fill","paint":{"fill-color":"${color.css()}"}}""")
    }
    fun line(name: String, color: Color, width: Double, id: String = name, opacity: Int = 1) {
        val size = if (name.startsWith("route")) {
            """["interpolate",["linear"],["zoom"],10,${width * .28},13,${width * .4},16,$width,19,${width * 3}]"""
        } else {
            """["interpolate",["exponential",1.6],["zoom"],10,${width * .026},12,${width * .086},16,$width,19,${width * 3}]"""
        }
        layers.add("""{"id":"$id","source":"$name","type":"line","layout":{"line-join":"round","line-cap":"round"},"paint":{"line-color":"${color.css()}","line-width":$size,"line-opacity":$opacity}}""")
    }
    areas("bay", p.water, listOf(Districts.bay))
    areas("docks", p.block, Districts.piers)
    sources.add(""" "footprints":{"type":"geojson","data":"asset://blocks.geojson"}""")
    layers.add("""{"id":"buildings","source":"footprints","type":"fill","minzoom":14,"paint":{"fill-color":"${p.street.css()}","fill-opacity":0.36}}""")
    areas("greens", p.park, Districts.parks)
    fun roads(name: String, data: List<List<Point>>) =
        source(name, "MultiLineString", data.joinToString(",", "[", "]") { it.line() })
    roads("minor", Districts.minor)
    roads("major", Districts.major)
    roads("highway", Districts.freeways)
    line("minor", p.street, 7.5)
    line("major", p.mainRoad, 14.0)
    line("highway", p.block, 22.0, "bridge")
    line("highway", p.mainRoad, 17.0)
    line("highway", p.street, 2.0, "median")
    layers.add("""{"id":"separator","source":"major","type":"line","minzoom":15,"paint":{"line-color":"${p.street.css()}","line-width":1.5,"line-dasharray":[4,4]}}""")
    for (slot in 0..1) {
        source(routeId(slot), "LineString", plan.points.line())
        line(routeId(slot), p.bg, 16.0, "casing$slot", 1 - slot)
        line(routeId(slot), p.route, 11.0, "path$slot", 1 - slot)
    }
    // The stretch already driven sits over the route in a quiet grey, as on other maps.
    source(DRIVEN, "LineString", listOf(plan.points.first(), plan.points.first()).line())
    line(DRIVEN, p.driven, 11.0, "driven")
    return """{"version":8,"sources":{${sources.joinToString(",")}},"layers":[${layers.joinToString(",")}]}"""
}
