package app.comma.navigation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.compositeOver
import app.comma.ui.Palette

private fun Color.css() = "#" + toArgb().toUInt().toString(16).takeLast(6)

/** Google's base map in the app palette: flat blocks, quiet labels, no points of interest. */
internal fun googleStyle(p: Palette): String {
    fun rule(feature: String?, element: String?, vararg stylers: String) = buildString {
        append("{")
        if (feature != null) append(""""featureType":"$feature",""")
        if (element != null) append(""""elementType":"$element",""")
        append(""""stylers":[${stylers.joinToString(",")}]}""")
    }
    fun color(c: Color) = """{"color":"${c.css()}"}"""
    val hidden = """{"visibility":"off"}"""
    return listOf(
        rule(null, "geometry", color(p.block)),
        // CityStyle draws building footprints at 36% street ink over the block.
        rule("landscape.man_made", "geometry.fill", color(p.street.copy(alpha = .36f).compositeOver(p.block))),
        rule(null, "labels.icon", hidden),
        rule(null, "labels.text.fill", color(p.muted)),
        rule(null, "labels.text.stroke", color(p.block)),
        rule("poi", null, hidden),
        rule("transit", null, hidden),
        // City and region names sit across the whole route at preview zoom.
        rule("administrative.locality", "labels", hidden),
        rule("administrative.province", "labels", hidden),
        rule("poi.park", "geometry", color(p.park), """{"visibility":"on"}"""),
        rule("road", "geometry", color(p.street)),
        rule("road.arterial", "geometry", color(p.mainRoad)),
        rule("road.highway", "geometry.fill", color(p.mainRoad)),
        rule("road.highway", "geometry.stroke", color(p.block)),
        rule("water", "geometry", color(p.water)),
    ).joinToString(",", "[", "]")
}
