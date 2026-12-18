package app.comma.core

import kotlin.math.abs
import kotlinx.serialization.json.*
import kotlin.test.*

class RouteTest {
    // Google's documented sample: (38.5, -120.2), (40.7, -120.95), (43.252, -126.453).
    private val sample = "_p~iF~ps|U_ulLnnqC_mqNvxq`@"

    // Two blocks north, then one block east, near the car's home position.
    private val north = "_`peFnrdjVwF?wF?"
    private val east = "oopeFnrdjV?sL"
    private val route = Route(listOf(
        RouteStep(north, Turn.Ahead, "S Van Ness Ave", "Head north on S Van Ness Ave"),
        RouteStep(east, Turn.Right, "Market St", "Turn right onto Market St"),
    ), 60)

    @Test fun decodesTheReferenceLine() {
        val points = decodeLine(sample)
        assertEquals(3, points.size)
        assertTrue(abs(points[0].lat - 38.5) < 1e-6 && abs(points[0].lon + 120.2) < 1e-6)
        assertTrue(abs(points[2].lat - 43.252) < 1e-6 && abs(points[2].lon + 126.453) < 1e-6)
    }

    @Test fun encodesTheReferenceLine() {
        assertEquals(sample, encodeLine(listOf(38.5 to -120.2, 40.7 to -120.95, 43.252 to -126.453)))
        val six = encodeLine(listOf(33.019782 to -96.708956, 33.019861 to -96.708978), 6)
        val back = decodeLine(six, 6)
        assertTrue(abs(back[1].lat - 33.019861) < 1e-7 && abs(back[1].lon + 96.708978) < 1e-7)
    }

    @Test fun realRouteGuidesByManeuverNotByVertex() {
        val plan = RoutePlan.of(Place("Cafe", "Market St", id = "abc"), route)
        assertTrue(plan.real)
        assertEquals(4, plan.points.size)
        val start = plan.at(0)
        // The bend-free vertex halfway up the first road is not a maneuver.
        assertEquals(Turn.Right, start.turn)
        assertEquals("Market St", start.road)
        assertEquals("S Van Ness Ave", start.street)
        assertEquals("Turn right onto Market St.", start.voice)
        val firstRoad = plan.points[0].distance(plan.points[2])
        assertTrue(abs(start.nextMeters - firstRoad) <= 1)
        val after = plan.at(plan.durationMs * 3 / 4)
        assertEquals(Turn.Arrive, after.turn)
        assertEquals("Market St", after.street)
        assertTrue(after.step > start.step)
        assertEquals(60_000, plan.durationMs, "driven at the service's average speed")
        assertTrue(plan.at(plan.durationMs).arrived)
        // The list of turns ahead starts with the one on the banner and ends with the arrival.
        val ahead = plan.ahead(start)
        assertEquals(listOf(Turn.Right, Turn.Arrive), ahead.map { it.turn })
        assertEquals(start.nextMeters, ahead.first().meters)
        assertTrue(abs(ahead.last().meters - plan.meters) <= 1)
        assertEquals(listOf(Turn.Arrive), plan.ahead(after).map { it.turn })
    }

    @Test fun aTimedRouteKeepsEachStretchsOwnSpeed() {
        val timed = Route(listOf(route.steps[0].copy(seconds = 40), route.steps[1].copy(seconds = 10)), 50)
        val plan = RoutePlan.of(Place("Cafe", "Market St", id = "abc"), timed)
        assertTrue(abs(plan.durationMs - 50_000) <= 1)
        val slow = plan.at(20_000)
        val fast = plan.at(45_000)
        assertTrue(fast.mph > slow.mph * 2, "the short quick stretch reads faster than the long slow one")
        val firstRoad = plan.points[0].distance(plan.points[2])
        assertTrue(abs(slow.traveled - firstRoad / 2) <= 1, "half the first stretch's time is half its length")
        assertEquals(Turn.Right, plan.at(39_000).turn)
        assertEquals(Turn.Arrive, plan.at(41_000).turn)
        assertTrue(plan.at(plan.durationMs).arrived)
        // A lane change takes time, not distance: the faster car is asked from further out.
        val far = slow.copy(turn = Turn.Right, nextMeters = 1_000)
        assertNull(DemoCar.need(far.copy(mph = 29)))
        assertEquals(Side.Right, DemoCar.need(far.copy(mph = 58)))
        // A route saved before stretches were timed is still driven at one speed.
        val old = RoutePlan.of(Place("Cafe", "Market St", id = "abc"), route)
        assertEquals(old.at(10_000).mph, old.at(50_000).mph)
    }

    @Test fun headingTurnsThroughACornerWithoutJumping() {
        for (place in destinations) {
            val plan = RoutePlan.forPlace(place)
            var last = plan.heading(0.0)
            var turned = 0.0
            for (meter in 1..plan.meters) {
                val next = plan.heading(meter.toDouble())
                val swing = abs((next - last + 540) % 360 - 180)
                assertTrue(swing < 6, "${place.name} swings $swing degrees in one meter at $meter m")
                turned += swing
                last = next
            }
            assertTrue(turned >= 90, "${place.name} has corners to turn through")
        }
    }

    @Test fun distancesAndBearingsHoldFarFromTheDemoCity() {
        val seattle = Point.at(47.6, -122.3)
        val east = Point.at(47.6, -122.2)
        val north = Point.at(47.7, -122.3)
        assertTrue(abs(seattle.distance(east) - 7_497) < 40, "a tenth of a degree east is ${seattle.distance(east)} m")
        assertTrue(abs(seattle.distance(north) - 11_119) < 20)
        assertTrue(abs(seattle.bearing(east) - 90) < .01)
        val corner = Point.at(47.7, -122.2)
        assertTrue(abs(seattle.bearing(corner) - 34.0) < .5, "bearing ${seattle.bearing(corner)}")
        assertTrue(abs(seattle.lat - 47.6) < 1e-9 && abs(east.lon + 122.2) < 1e-9)
    }

    @Test fun tripKeepsItsRouteAcrossSaves() {
        val place = Place("Cafe", "Market St", id = "abc")
        val state = CompanionState().start(place, 1_000, route)
        val restored = CompanionCodec.decode(CompanionCodec.encode(state))
        assertEquals(route, restored.active?.route)
        assertTrue(restored.active!!.plan.real)
        assertEquals(route, RouteCodec.decode(RouteCodec.encode(route)))
        assertNull(RouteCodec.decode("not json"))
    }

    @Test fun tripsSavedBeforeRealRoutesStillLoad() {
        val old = CompanionCodec.encode(CompanionState().start(destinations[0], 1_000))
            .replace(",\"route\":null", "").replace(",\"id\":null", "")
        val restored = CompanionCodec.decode(old)
        assertFalse(restored.active!!.plan.real)
        assertEquals(RoutePlan.forPlace(destinations[0]).points, restored.active!!.plan.points)
    }

    @Test fun theCameraLeansIntoATurnBeforeTheCarGetsThere() {
        fun off(a: Double, b: Double) = (a - b + 540) % 360 - 180
        destinations.forEach { place ->
            val plan = RoutePlan.forPlace(place)
            var early = false
            var last = plan.view(0.0)
            for (m in 0..plan.meters) {
                val heading = plan.heading(m.toDouble())
                val view = plan.view(m.toDouble())
                val lead = off(view, heading)
                // Never far from the car, and never a jump from one metre to the next.
                assertTrue(kotlin.math.abs(lead) <= RoutePlan.VIEW_LEAD + 1e-6, "$place at $m leads $lead")
                assertTrue(kotlin.math.abs(off(view, last)) < 8, "$place jumps at $m")
                // The lean begins while the car still points straight down its road.
                if (kotlin.math.abs(lead) > RoutePlan.VIEW_LEAD * .7 && kotlin.math.abs(off(heading, plan.heading((m - 30.0).coerceAtLeast(0.0)))) < 1) early = true
                last = view
            }
            assertTrue(early, "$place never leans early")
            // On a long straight the camera looks exactly where the car does.
            assertEquals(plan.heading(1.0), plan.view(1.0), 1e-6)
            assertEquals(plan.at(0).bearing, plan.at(0).view, 1e-6)
        }
    }

    /** A step along a 2 km straight line north, with an intersection every 100 m. */
    private fun step(line: String): JsonObject = buildJsonObject {
        put("geometry", line)
        putJsonArray("intersections") {
            for (i in 0..20) addJsonObject { putJsonArray("location") { add(-96.7); add(33.0 + i * 0.0009) } }
        }
    }

    private fun kept(line: String) = (TurnPilot.prune(JsonArray(listOf(step(line))))[0].jsonObject["intersections"] as JsonArray).size

    @Test
    fun pruningKeepsTheFirstCrossingAndThoseNearTheTurn() {
        val good = encodeLine((0..20).map { 33.0 + it * 0.0009 to -96.7 }, 6)
        assertEquals(2, kept(good))
    }

    @Test
    fun aStepWhoseLineDoesNotReadStaysWhole() {
        val good = encodeLine(listOf(33.0 to -96.7, 33.018 to -96.7), 6)
        assertEquals(21, kept(good.dropLast(1)), "a cut-off last value")
        assertEquals(21, kept(good + " "), "a character outside the format")
        assertEquals(21, kept(encodeLine(listOf(95.0 to -96.7, 33.018 to -96.7), 6)), "a latitude off the globe")
    }
}
