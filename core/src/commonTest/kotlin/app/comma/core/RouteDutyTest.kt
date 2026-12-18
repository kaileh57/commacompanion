package app.comma.core

import app.comma.core.RouteDuty.Step
import kotlin.test.*

/** The status fields the car adds after the golden corpus was written: route.running, route.waiting and route.turns. */
class RouteDutyTest {
    private val now = 1_765_900_100_000L
    private val ask = NavStatus.Request(seq = 4, sinceMs = 9_000, pose = NavStatus.Pose(33.0, -96.7))

    private fun status(id: String?, state: String, running: String? = null, waiting: String? = null, reason: String? = null,
                       request: NavStatus.Request? = null, seq: Long = 2) =
        NavStatus(v = 1, boot = "b", seq = seq, onroad = true, request = request,
            route = NavStatus.RouteStatus(id, state, reason = reason, running = running, waiting = waiting))

    @Test
    fun aRefusalOfAnotherDocumentKeepsTheRunningRoute() {
        val s = status("far-1", "rejected", running = "trip-1", reason = "farFromCar")
        assertTrue(s.drives("trip-1"))
        assertFalse(s.drives("far-1"))
        assertEquals("trip-1", s.held)
        assertEquals(Step.Hold, RouteDuty.step("trip-1", s, RouteDuty.Memory(), now))
    }

    @Test
    fun aRefusedAnswerIsRoutedAgainWhileTheOldRouteRuns() {
        val s = status("trip-2", "rejected", running = "trip-1", reason = "stale", request = ask)
        val m = RouteDuty.Memory(sent = setOf("trip-1"), pending = "trip-2", pendingKey = RouteAsk.of(s)!!.key, pendingAt = now)
        assertEquals(Step.AnswerRefused("trip-2", "stale"), RouteDuty.step("trip-1", s, m, now))
        // Once the refusal is taken in, the open request is answered again.
        assertEquals(Step.Answer, RouteDuty.step("trip-1", s, m.copy(pending = null), now))
    }

    @Test
    fun anAnswerTheCarHoldsForTheTurnIsNotRoutedAgain() {
        val s = status("trip-1", "active", waiting = "trip-2", request = ask)
        val m = RouteDuty.Memory(sent = setOf("trip-1"), pending = "trip-2", pendingKey = RouteAsk.of(s)!!.key,
            pendingAt = now - RouteDuty.ANSWER_MS * 4)
        assertEquals(Step.Wait, RouteDuty.step("trip-1", s, m, now))
        assertEquals(Step.Adopt("trip-2"), RouteDuty.step("trip-1", status("trip-2", "active", seq = 3), m, now))
    }

    @Test
    fun aRerouteAskedWithoutAFixIsStillAnswered() {
        // navd leaves request.pose out when the reroute opens with no fix, under an overpass say.
        val blind = ask.copy(pose = NavStatus.Pose())
        val s = status("trip-1", "rerouting", running = "trip-1", request = blind)
        val asked = RouteAsk.of(s)!!
        assertNull(asked.pose)
        assertEquals(Step.Answer, RouteDuty.step("trip-1", s, RouteDuty.Memory(sent = setOf("trip-1")), now))
    }

    @Test
    fun aRouteRequestCarriesItsDestination() {
        val connect = ask.copy(kind = "route", destination = NavStatus.Destination(32.7, -117.1))
        val asked = RouteAsk.of(status("dest-1", "pending", request = connect))!!
        assertEquals("route", asked.kind)
        assertEquals(NavStatus.Destination(32.7, -117.1), asked.destination)
        assertNull(RouteAsk.of(status("trip-1", "rerouting", request = ask))!!.destination)
    }

    @Test
    fun aRouteHeldForTheTurnIsNeverResent() {
        val s = status("trip-0", "active", waiting = "trip-1")
        assertEquals(Step.Wait, RouteDuty.step("trip-1", s, RouteDuty.Memory(), now))
    }

    @Test
    fun receiptsReadTheNewFields() {
        val before = status(null, "idle", seq = 1)
        assertEquals(Receipt.Deferred, Receipt.of("trip-2", before, status("trip-1", "active", waiting = "trip-2")))
        assertEquals(Receipt.Taken("active"), Receipt.of("trip-1", before, status("far-1", "rejected", running = "trip-1")))
        assertEquals(Receipt.Refused("farFromCar"),
            Receipt.of("far-1", before, status("far-1", "rejected", running = "trip-1", reason = "farFromCar")))
    }

    @Test
    fun theDriverTakesTheTurnsWhenTheCarSaysSo() {
        val s = NavStatus(v = 1, boot = "b", seq = 2, route = NavStatus.RouteStatus("trip-1", "active", turns = "driver"))
        assertEquals("You take the turns", CarFeed.lasting(s))
    }

    @Test
    fun anArrivalSeenOnceIsNeverResent() {
        val idle = NavStatus(v = 1, boot = "b2", seq = 1, onroad = true)
        val m = RouteDuty.Memory(sent = setOf("trip-1"), heldAt = now - 60_000, heldBoot = "b", arrived = true)
        assertEquals(Step.Finish(null), RouteDuty.step("trip-1", idle, m, now))
    }

    @Test
    fun aRestartedCommaGetsTheRouteOnlyWhileDrivingAwayFromTheEnd() {
        val m = RouteDuty.Memory(sent = setOf("trip-1"), heldAt = now - 60_000, heldBoot = "b")
        val parked = NavStatus(v = 1, boot = "b2", seq = 1, onroad = false)
        val driving = parked.copy(onroad = true)
        assertEquals(Step.Dropped, RouteDuty.step("trip-1", parked, m, now))
        assertEquals(Step.Send, RouteDuty.step("trip-1", driving, m, now))
        assertEquals(Step.Dropped, RouteDuty.step("trip-1", driving, m, now, nearEnd = true))
        // The same boot, as after a link drop: the route goes back.
        assertEquals(Step.Send, RouteDuty.step("trip-1", parked.copy(boot = "b"), m, now))
    }

    @Test
    fun aRefusedAnswerIsAnsweredAgainDuringTheRefusalOfACarWithoutRunning() {
        val s = status("trip-2", "rejected", reason = "stale", request = ask)
        val m = RouteDuty.Memory(sent = setOf("trip-1", "trip-2"))
        assertEquals(Step.Wait, RouteDuty.step("trip-1", s, m, now))
        assertEquals(Step.Answer, RouteDuty.step("trip-1", s, m, now, lastHeld = "trip-1"))
    }

    @Test
    fun aDeferredAnswerReadsAsWaitingNotRerouting() {
        assertEquals("New route waits for the turn to finish",
            CarFeed.lasting(status("trip-1", "rerouting", waiting = "trip-2", reason = "missedTurn")))
    }

    @Test
    fun wholeFloatsReadAsIntegers() {
        val text = """{"v":1,"boot":"b","seq":5.0,"route":{"id":"trip-1","state":"active"},
            "car":{"pilot":"Engaged","laneTimer":1.0}}"""
        val s = assertNotNull(NavStatus.parse(text))
        assertEquals(5L, s.seq)
        assertEquals(1, s.car?.laneTimer)
        assertNull(NavStatus.parse("""{"v":1,"seq":5.5}"""))
    }

    @Test
    fun commaConnectsDestinationHasNoName() {
        val text = """{"v":1,"boot":"b","seq":1,"route":{"id":"dest-1","state":"pending","running":null,"turns":"driver"},
            "request":{"seq":1,"kind":"route","destination":{"lat":33.02,"lon":-96.7,"name":null}}}"""
        val s = assertNotNull(NavStatus.parse(text))
        assertEquals("", s.request?.destination?.name)
        assertNull(s.parent)
    }
}
