package app.comma.core

import kotlin.test.*

class CarTest {
    private val engaged = CarLive(true, Pilot.Engaged, 45)

    @Test fun thePhoneAsksAndTheCarAnswers() {
        assertNull(lanePrompt(null, engaged))
        assertEquals(LanePrompt.Signal(Side.Right), lanePrompt(Side.Right, engaged))
        // Ignored, the request turns into a plain instruction; a signal still gets its answer.
        assertEquals(LanePrompt.Signal(Side.Right), lanePrompt(Side.Right, engaged, LANE_IGNORE_MS - 1))
        assertEquals(LanePrompt.Keep(Side.Right), lanePrompt(Side.Right, engaged, LANE_IGNORE_MS))
        assertEquals(LanePrompt.Nudge(Side.Right),
            lanePrompt(Side.Right, engaged.copy(blinker = Side.Right, lane = LaneStage.Waiting), LANE_IGNORE_MS))
        val signalled = engaged.copy(blinker = Side.Right, lane = LaneStage.Waiting)
        assertEquals(LanePrompt.Nudge(Side.Right), lanePrompt(Side.Right, signalled))
        assertEquals(LanePrompt.Waiting(Side.Right), lanePrompt(Side.Right, signalled.copy(laneTimer = 3)))
        assertEquals(LanePrompt.Blocked(Side.Right), lanePrompt(Side.Right, signalled.copy(blindSpot = Side.Right)))
        assertEquals(LanePrompt.Changing(Side.Right), lanePrompt(Side.Right, signalled.copy(lane = LaneStage.Changing)))
        // A lane change the driver chose is mirrored even when the route asked for nothing.
        assertEquals(LanePrompt.Changing(Side.Left),
            lanePrompt(null, engaged.copy(blinker = Side.Left, lane = LaneStage.Changing)))
    }

    @Test fun aCarThatWillNotChangeLanesGetsAPlainInstruction() {
        val keep = LanePrompt.Keep(Side.Left)
        assertEquals(keep, lanePrompt(Side.Left, CarLive(true, Pilot.Ready, 45)))
        assertEquals(keep, lanePrompt(Side.Left, engaged.copy(mph = 12)))
        assertEquals(keep, lanePrompt(Side.Left, engaged.copy(laneTimer = -1)))
        assertEquals(keep, lanePrompt(Side.Left, CarLive(true, Pilot.Ready, 45, blinker = Side.Left)))
        assertEquals(Tone.Plain, keep.tone)
        assertEquals(Tone.Warn, LanePrompt.Blocked(Side.Left).tone)
    }

    @Test fun everyPromptIsShort() {
        val all = Side.entries.flatMap { listOf(LanePrompt.Keep(it), LanePrompt.Signal(it), LanePrompt.Nudge(it),
            LanePrompt.Waiting(it), LanePrompt.Blocked(it), LanePrompt.Changing(it)) }
        assertTrue(all.all { it.text.length <= 18 && it.text.split(' ').size <= 4 })
    }

    @Test fun engagementAndRidesAreIndependent() {
        val (prius, rav4, civic) = Garage.demo
        assertFalse(DemoCar.parked(prius).onroad)
        assertFalse(DemoCar.parked(civic).onroad)
        // Engaged with no ride.
        assertEquals(Pilot.Engaged, DemoCar.parked(rav4).pilot)
        // How a car is reached says nothing about whether it is moving.
        assertFalse(DemoCar.parked(prius.copy(connection = ConnectionState.Lte)).onroad)
        assertFalse(DemoCar.parked(rav4.copy(connection = ConnectionState.Offline)).onroad)
        // A ride with the driver steering, then engaged.
        val plan = RoutePlan.forPlace(destinations[6])
        assertEquals(Pilot.Ready, DemoCar.riding(prius, plan.at(2_000)).pilot)
        val states = (0..plan.durationMs step 500).map { DemoCar.riding(prius, plan.at(it)) }
        assertTrue(states.all { it.onroad })
        assertTrue(Pilot.Engaged in states.map { it.pilot } && Pilot.Overriding in states.map { it.pilot })
        assertEquals(Pilot.Ready, DemoCar.riding(prius, plan.at(plan.durationMs)).pilot)
    }

    @Test fun aDemoRideActsOutEveryLaneStage() {
        val seen = Garage.demo.take(2).flatMap { car ->
            destinations.flatMap { place ->
                val plan = RoutePlan.forPlace(place)
                (0..plan.durationMs step 250).mapNotNull { t ->
                    val g = plan.at(t)
                    lanePrompt(DemoCar.need(g), DemoCar.riding(car, g))?.let { it::class }
                }
            }
        }.toSet()
        assertEquals(setOf(LanePrompt.Signal::class, LanePrompt.Nudge::class, LanePrompt.Waiting::class,
            LanePrompt.Blocked::class, LanePrompt.Changing::class, LanePrompt.Keep::class), seen)
    }

    @Test fun aDestinationReachesOnlyCarsThatCanTakeOne() {
        val (prius, rav4) = Garage.demo
        assertEquals(Handoff.Sending, handoff(prius, 0))
        assertEquals(Handoff.OnCar, handoff(prius, prius.connection.sendMs))
        assertEquals(Handoff.Failed, handoff(prius.copy(connection = ConnectionState.Offline), 60_000))
        assertEquals(Handoff.Sending, handoff(prius.copy(connection = ConnectionState.Offline), 100))
        assertEquals(Handoff.Phone, handoff(rav4, 60_000))
    }

    @Test fun drivesCarryTheirEndsAndAddUp() {
        val now = 1_700_000_000_000
        val state = CompanionState(drives = seedDrives(now))
        assertTrue(state.history.all { it.origin.isNotEmpty() && it.origin != it.title && it.ended > it.timestamp })
        assertEquals(Totals(state.history.sumOf { it.meters.toLong() }, 8, state.history.sumOf { it.durationSec.toLong() }),
            state.totals)
        val newest = state.history.maxOf { it.timestamp }
        assertEquals(1, state.history.within(from = newest).size)
        assertEquals(7, state.history.within(to = newest - 1).size)
        assertEquals(8, state.history.within().size)
        val done = state.start(destinations[2], now).finish(now + 90_000)
        assertEquals("South Van Ness Ave", done.drives.first().origin)
    }
}
