package app.comma

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import androidx.car.app.navigation.model.RoutingInfo
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.comma.auto.*
import app.comma.core.*
import app.comma.navigation.*
import app.comma.ui.palettes
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationTest {
    @Test fun textAndGeoImports() {
        assertNull(placeFrom(Intent(Intent.ACTION_MAIN)))
        fun text(s: String) = placeFrom(Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_TEXT, s))
        assertEquals("Twin Peaks", text("https://maps.google.com/maps?q=Twin+Peaks")?.name)
        assertEquals("Union Square", text("Union Square\nhttps://maps.app.goo.gl/demo")?.name)
        assertEquals("Ferry Building", text("https://maps.apple.com/?q=Ferry%20Building")?.name)
        assertEquals("Golden Gate Park", text("https://www.google.com/maps/place/Golden+Gate+Park/@37.123")?.name)
        assertEquals("Ocean Beach", placeFrom(Intent(Intent.ACTION_VIEW, "geo:0,0?q=Ocean%20Beach".toUri()))?.name)
    }

    @Test fun offlineMapUsesRouteGeometry() {
        val plan = RoutePlan.forPlace(destinations.first())
        val style = JSONObject(cityStyle(palettes.getValue(Theme.Obsidian), plan))
        val coordinates = style.getJSONObject("sources").getJSONObject("route").getJSONObject("data")
            .getJSONObject("geometry").getJSONArray("coordinates")
        assertEquals(plan.points.size, coordinates.length())
        assertEquals(plan.points.last().lon, coordinates.getJSONArray(coordinates.length() - 1).getDouble(0), .000001)
        assertFalse(style.toString().contains("https:"))
    }

    @Test fun autoTemplateAndProjectedSurface() {
        val state = CompanionState().start(destinations.first(), 1000L)
        val trip = state.active!!
        val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        for (time in listOf(1000L, 30_000L, 65_000L, 900_000L)) {
            val g = trip.frame(time)
            val auto = CarInstruction(trip, g, false)
            val template = auto.template(true, {}, {})
            assertTrue(template.navigationInfo is RoutingInfo)
            assertEquals(2, template.actionStrip!!.actions.size)
            assertEquals(1, auto.trip.destinations.size)
            assertEquals(g.road, auto.trip.steps.single().road.toString())
            drawRoute(Canvas(bitmap), state, g, true, Rect(0, 0, 1280, 720))
            assertEquals(palettes.getValue(Theme.Obsidian).text.toArgb(), bitmap.getPixel(806, 518))
        }
    }
}
