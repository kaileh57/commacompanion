package app.comma.core

import kotlin.math.abs
import kotlin.test.*

class CarFeedTest {
    // Two blocks north, then one block east, as in RouteTest; a second copy far from the demo city.
    private val route = Route(listOf(
        RouteStep("_`peFnrdjVwF?wF?", Turn.Ahead, "S Van Ness Ave"),
        RouteStep("oopeFnrdjV?sL", Turn.Right, "Market St"),
    ), 60)
    private val plan = RoutePlan.of(Place("Cafe", "Market St", id = "abc"), route)

    @Test fun projectsAFixOntoTheLine() {
        val mid = plan.points[1]
        val off = Point(mid.x + 8, mid.y)
        assertTrue(abs(plan.project(off) - plan.project(mid)) < 1.0)
        val end = plan.points.last()
        assertEquals(plan.meters.toDouble(), plan.project(end), 1.0)
        // A hint keeps the answer near where the car last was.
        assertTrue(plan.project(plan.points[2], hint = plan.project(plan.points[2])) > plan.project(plan.points[1]))
    }

    @Test fun projectsFarFromTheDemoCity() {
        val east = encodeLine(listOf(33.0198 to -96.7090, 33.0198 to -96.6990), 6)
        val far = RoutePlan.of(Place("Plano", "", lat = 33.0198, lon = -96.6990), Route(listOf(RouteStep(east, Turn.Ahead, "15th", precision = 6)), 60))
        val halfway = far.project(Point.at(33.0199, -96.7040))
        assertEquals(far.meters / 2.0, halfway, far.meters * .01)
    }

    @Test fun guidesFromWhereTheCarIs() {
        val pose = CarPose(plan.points[1].lat, plan.points[1].lon, 0.0, 10.0, 1_000)
        val covered = CarFeed.covered(plan, pose, null, null, 2_000)
        assertEquals(plan.project(plan.points[1]) + 10.0, covered, .5)
        val g = CarFeed.guidance(plan, covered, 0, 2_000, 10.0, arrived = false)
        assertEquals(Turn.Right, g.turn)
        assertEquals(22, g.mph)
        assertTrue(g.remaining in 1 until plan.meters)
        assertTrue(CarFeed.guidance(plan, covered, 0, 2_000, 10.0, arrived = true).arrived)
        // A reading is carried forward two seconds at most.
        assertEquals(covered + 10.0, CarFeed.covered(plan, pose, null, null, 9_000), .1)
    }

    @Test fun lanePromptsWaitForTheDriversStalk() {
        fun status(need: String?, stage: String = "Off", blinker: String? = null, blind: String? = null, timer: Int = 0) =
            NavStatus(lane = NavStatus.Lane(need, stage = stage), car = NavStatus.CarState("Engaged", blinker, blind, timer))
        assertNull(CarFeed.lane(status(null)))
        assertEquals(LanePrompt.Signal(Side.Left), CarFeed.lane(status("left", "Waiting")))
        // A navigation lane change starts on the stalk alone: never a nudge of the wheel.
        assertEquals(LanePrompt.Waiting(Side.Left), CarFeed.lane(status("left", "Waiting", "Left")))
        assertEquals(LanePrompt.Waiting(Side.Left), CarFeed.lane(status("left", "Waiting", "Left", timer = 3)))
        assertEquals(LanePrompt.Blocked(Side.Right), CarFeed.lane(status("right", "Waiting", "Right", "Right", 3)))
        assertEquals(LanePrompt.Changing(Side.Right), CarFeed.lane(status("right", "Changing", "Right")))
        assertEquals(LanePrompt.Keep(Side.Right), CarFeed.lane(status("right", timer = -1)))
    }

    @Test fun readsWhoDrives() {
        assertEquals(Pilot.Engaged, CarFeed.pilot("lat_only", true))
        assertEquals(Pilot.Overriding, CarFeed.pilot("override", true))
        assertEquals(Pilot.Ready, CarFeed.pilot("disengaged", true))
        assertEquals(Pilot.Off, CarFeed.pilot(null, false))
        val live = CarFeed.live(NavStatus(car = NavStatus.CarState(blinker = "Left")), "engaged", 13.4, true)
        assertEquals(30, live.mph)
        assertEquals(Side.Left, live.blinker)
        assertTrue(live.engaged)
    }
}
