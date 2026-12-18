package app.comma.link

import app.comma.core.*
import app.comma.core.RouteDuty.Step
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import org.junit.Assert

/**
 * The car's own status documents, written by navd in simulated drives (`turnpilot/nav/tests/fixtures/status`),
 * read the way the app reads them. Each case checks what its README row says the app does.
 */
class GoldenStatusTest {
    private val dir = File(System.getProperty("user.dir"), "../../turnpilot/openpilot/turnpilot/nav/tests/fixtures/status").canonicalFile
    private val now = 1_765_900_100_000L

    private fun <T> assertEquals(expected: T, actual: T, message: String? = null) = Assert.assertEquals(message, expected, actual)
    private fun assertTrue(value: Boolean, message: String? = null) = Assert.assertTrue(message, value)
    private fun assertFalse(value: Boolean) = Assert.assertFalse(value)
    private fun assertNull(value: Any?, message: String? = null) = Assert.assertNull(message, value)
    private fun assertNotEquals(unexpected: Any?, actual: Any?) = Assert.assertNotEquals(unexpected, actual)
    private fun <T : Any> assertNotNull(value: T?, message: String? = null): T { Assert.assertNotNull(message, value); return value!! }

    /**
     * The corpus lives in the turnpilot checkout beside this one. Without it the cases are skipped, said aloud;
     * with TURNPILOT_FIXTURES set, as on a machine that has both, a missing corpus fails.
     */
    private fun corpus() {
        if (dir.isDirectory) return
        Assert.assertNull("TurnPilot fixtures missing at $dir", System.getenv("TURNPILOT_FIXTURES"))
        System.err.println("GoldenStatusTest skipped: no TurnPilot fixtures at $dir")
        assumeTrue(false)
    }

    private fun doc(name: String): NavStatus {
        corpus()
        return assertNotNull(NavStatus.parse(File(dir, "$name.json").readText()), name)
    }

    private fun step(name: String, carRoute: String = "trip-1", m: RouteDuty.Memory = RouteDuty.Memory()) =
        RouteDuty.step(carRoute, doc(name), m, now)

    @Test
    fun everyDocumentReads() {
        corpus()
        val files = dir.listFiles { f -> f.extension == "json" }.orEmpty()
        assertTrue(files.size >= 58, "corpus has ${files.size} files")
        files.forEach { f ->
            val s = assertNotNull(NavStatus.parse(f.readText()), f.name)
            assertTrue(s.speaksV1, f.name)
        }
    }

    @Test
    fun theTripEndsWhenTheCarEndsIt() {
        assertEquals(Step.Hold, step("arrived", "trip-arrive"))
        assertEquals(Step.Finish(null), step("arrived_route_cleared", "trip-arrive"))
        assertEquals(Step.Finish("Route cancelled on the comma"), step("ended_cancelled"))
        assertEquals(Step.Finish("Route expired on the comma"), step("ended_expired"))
        val reroutes = RouteDuty.Memory(sent = setOf("trip-1", "trip-2", "trip-3"))
        assertEquals(Step.Finish("Navigation ended: repeated reroutes"), step("ended_repeated_reroutes", "trip-3", reroutes))
    }

    @Test
    fun theCarsRequestIsAnsweredOnceAndAdoptedWhenDriven() {
        assertEquals(Step.Answer, step("rerouting_off_route"))
        assertEquals(Step.Answer, step("rerouting_missed_turn"))
        assertEquals(Step.Answer, step("suspended_no_new_route"))
        assertEquals(Step.Answer, step("rerouting_after_navd_restart"))
        val ask = RouteAsk.of(doc("rerouting_off_route"))!!
        assertEquals(Step.Hold, step("rerouting_off_route", m = RouteDuty.Memory(answered = setOf(ask.key))))
        val sent = RouteDuty.Memory(pending = "trip-2", pendingKey = ask.key, pendingAt = now - 1_000)
        assertEquals(Step.Wait, step("rerouting_off_route", m = sent))
        // An answer the car never named is routed again once its time is up.
        assertEquals(Step.Answer, step("rerouting_off_route", m = sent.copy(pendingAt = now - RouteDuty.ANSWER_MS - 1)))
        assertEquals(Step.Adopt("trip-2"), step("active_rerouted", m = sent))
        assertEquals(Step.AnswerRefused("trip-2", "stale"), step("rejected_stale_answer", m = sent))
        // A destination the comma has from comma connect is not written over, unless the driver says so.
        assertEquals(Step.Yield, step("pending_destination"))
        assertEquals(Step.Send, step("pending_destination", m = RouteDuty.Memory(forced = true)))
        // An answer the car took while the phone lost track of it is still followed.
        assertEquals(Step.Adopt("trip-2"), step("active_resumed_late_answer", m = RouteDuty.Memory(pending = "trip-2")))
        assertEquals(Step.Adopt("trip-2"), step("active_resumed_late_answer", m = RouteDuty.Memory(sent = setOf("trip-1", "trip-2"))))
        assertEquals(Step.Answer, step("rerouting_after_navd_restart_read_back"))
        assertEquals(Step.Answer, step("rerouting_far_at_first_fix"))
    }

    @Test
    fun aRouteIsSentOnlyWhenTheCarHasNone() {
        assertEquals(Step.Send, step("idle_onroad"))
        assertEquals(Step.Wait, step("idle_onroad", m = RouteDuty.Memory(sentHere = true)))
        assertEquals(Step.Dropped, step("idle_onroad", m = RouteDuty.Memory(heldAt = now - RouteDuty.EXPIRE_MS - 1)))
        assertEquals(Step.Wait, step("active_rerouted"), "trip-1 is abandoned")
        listOf("active_committed", "active_done", "active_executing", "active_no_profile_handback", "active_parked_accepted",
            "active_phone_lost", "active_prepare").forEach { assertEquals(Step.Hold, step(it), it) }
        assertEquals(Step.Hold, step("active_replacement_taken_over", "trip-2"))
        assertEquals(Step.Send, step("idle_parked"))
        // Another sender's route held on the car: the trip goes out on top of it, naming it as parent.
        assertEquals(Step.Send, step("held_provider_parked"))
        listOf("active_cruising", "replace_pending", "active_manual_handback", "suspended_gps_lost").forEach {
            assertEquals(Step.Hold, step(it), it)
        }
        // While the car shows its refusal of another document, it still drives trip-1: nothing is resent, whether
        // the car names that route in route.running or the phone remembers it.
        dir.listFiles { f -> f.name.startsWith("rejected_") }.orEmpty().forEach { f ->
            val s = doc(f.nameWithoutExtension)
            assertNotEquals(Step.Send, RouteDuty.step("trip-1", s, RouteDuty.Memory(), now))
            assertNotEquals(Step.Send, RouteDuty.step("trip-1", s, RouteDuty.Memory(), now, lastHeld = "trip-1"))
        }
    }

    @Test
    fun theScreenFollowsTheRouteTheCarDrives() {
        assertTrue(doc("rejected_far_from_car").drives("trip-1"))
        doc("rejected_abandoned").let { assertEquals(it.route.running == "trip-1", it.drives("trip-1")) }
        assertTrue(doc("active_cruising").drives("trip-1"))
        assertFalse(doc("idle_onroad").drives("trip-1"))
        assertEquals(Receipt.Taken("active"), Receipt.of("trip-2", null, doc("active_rerouted")))
        assertEquals(Receipt.Refused("cancelled"), Receipt.of("trip-1", null, doc("ended_cancelled")))
        assertEquals(Receipt.Refused("farFromCar"), Receipt.of("far-1", null, doc("rejected_far_from_car")))
    }

    @Test
    fun theSignalPromptShowsOnlyWhileTheCarAsks() {
        assertEquals(Notice("Signal right: Oak St", NoticeTone.Ask), CarFeed.signalNotice(doc("active_armed_signal_wanted")))
        assertEquals(NoticeTone.Done, CarFeed.signalNotice(doc("active_armed_signal_on"))?.tone)
        assertEquals(NoticeTone.Missed, CarFeed.signalNotice(doc("active_signal_late"))?.tone)
        assertEquals(Side.Left, CarFeed.live(doc("idle_parked_blinker_left"), null, null, false).blinker)
        assertEquals(Side.Right, CarFeed.live(doc("active_committed"), "engaged", 10.0, true).blinker)
        assertEquals("Signal right: Oak St", CarFeed.signal(doc("active_armed_signal_wanted")))
        assertEquals("Signal right: Oak St", CarFeed.signal(doc("active_armed_signal_cancelled")))
        listOf("active_armed_signal_on", "active_signal_late", "active_signal_late_then_signalled",
            "rerouting_off_route_after_prompt", "suspended_gps_lost_after_prompt").forEach {
            assertNull(CarFeed.signal(doc(it)), it)
        }
    }

    @Test
    fun lastingStatesStayOnScreen() {
        assertEquals("Navigation paused: GPS lost", CarFeed.lasting(doc("suspended_gps_lost")))
        assertEquals("No new route", CarFeed.lasting(doc("suspended_no_new_route")))
        assertEquals("Navigation paused: phone not connected", CarFeed.lasting(doc("suspended_phone_lost")))
        assertEquals("Rerouting", CarFeed.lasting(doc("rerouting_skipped_turn")))
        assertEquals("New route waits for the turn to finish", CarFeed.lasting(doc("replace_pending")))
        assertEquals("Turn ahead: you take it", CarFeed.lasting(doc("active_manual_handback")))
        // The car reports turns "driver" during a handback too; the specific words still win.
        val handback = doc("active_manual_handback")
        assertEquals("Turn ahead: you take it", CarFeed.lasting(handback.copy(route = handback.route.copy(turns = "driver"))))
        assertNull(CarFeed.lasting(doc("active_committed")))
        assertNull(CarFeed.lasting(doc("active_cruising")))
    }

    @Test
    fun laneChangesAskForTheStalk() {
        assertEquals(LanePrompt.Signal(Side.Left), CarFeed.lane(doc("active_lane_waiting")))
        assertEquals(LanePrompt.Waiting(Side.Left), CarFeed.lane(doc("active_lane_waiting_signalled")))
        assertEquals(LanePrompt.Changing(Side.Left), CarFeed.lane(doc("active_lane_changing")))
        assertNull(CarFeed.lane(doc("active_cruising")))
    }

    @Test
    fun anAnswerTheCarDroppedForANewRerouteIsNeverResent() {
        val held = doc("rerouting_answer_waiting")
        val ask = assertNotNull(held.request)
        val m = RouteDuty.Memory(sent = setOf("trip-1", "trip-2"), pending = "trip-2", pendingKey = ask.seq to ask.sinceMs,
            pendingAt = now - 60_000)
        // The car holds trip-2 behind the turn: the phone waits, and says so.
        assertEquals(Step.Wait, RouteDuty.step("trip-1", held, m, now))
        assertEquals("New route waits for the turn to finish", CarFeed.lasting(held))
        // The turn was missed: the car drops trip-2 and asks again. The new request gets a new route, not trip-2.
        val dropped = held.copy(route = held.route.copy(waiting = null),
            request = ask.copy(seq = ask.seq + 1, sinceMs = ask.sinceMs + 5_000))
        assertEquals(Step.Answer, RouteDuty.step("trip-1", dropped, m, now))
        assertEquals("trip-1", dropped.parent)
    }

    @Test
    fun theParentIsTheRouteTheCarDrives() {
        assertEquals("trip-1", doc("active_prepare").parent)
        assertNull(doc("held_provider_parked").parent, "a route the car only shows is not driven")
        assertNull(doc("pending_destination").parent)
        dir.listFiles { f -> f.name.startsWith("rejected_") }.orEmpty().forEach { f ->
            val s = doc(f.nameWithoutExtension)
            assertEquals(s.route.running, s.parent, f.name)
        }
    }

    @Test
    fun aBareDestinationAsksForARouteToItself() {
        // With no trip on the phone, the link routes there from where the car asked, and answers its seq.
        val ask = RouteAsk.of(doc("pending_destination"))!!
        assertEquals("route", ask.kind)
        assertEquals(1L, ask.seq)
        assertEquals(32.705396, ask.destination?.lat)
        assertTrue(ask.pose != null)
        assertEquals(ask, CarDuty.destination(doc("pending_destination"), null, 0))
        // A reroute or a refused reroute answer is the trip's to answer, not a destination's.
        assertNull(CarDuty.destination(doc("rejected_stale_answer"), null, 0))
        assertNull(CarDuty.destination(doc("rerouting_missed_turn"), null, 0))
    }

    @Test
    fun theLinkReroutesOnlyTheRoutesItOwns() {
        assertEquals(RouteAsk.of(doc("rerouting_missed_turn")), CarDuty.reroute(doc("rerouting_missed_turn"), setOf("trip-1"), null, 0))
        assertNull(CarDuty.reroute(doc("rerouting_missed_turn"), setOf("other"), null, 0))
        // An answer the car holds for the turn is not sent again.
        val waiting = doc("rerouting_answer_waiting")
        val ask = RouteAsk.of(waiting)!!
        val sent = CarDuty.Answered(waiting.route.waiting!!, ask.key, 0)
        assertNull(CarDuty.reroute(waiting, setOf(waiting.held!!), sent, RouteDuty.ANSWER_MS * 4))
    }

    @Test
    fun anEndLeavesTheNextTripsWaitingRouteAlone() {
        // trip-2 waits behind the turn to replace trip-1: a second cancel of trip-1 would drop it.
        assertEquals(CarDuty.End.Wait, CarDuty.end(doc("replace_pending"), setOf("trip-1"), "trip-1", 0, 10_000))
        assertEquals(CarDuty.End.Done, CarDuty.end(doc("active_replacement_taken_over"), setOf("trip-1"), "trip-1", 0, 10_000))
        assertEquals(CarDuty.End.Cancel("trip-1"), CarDuty.end(doc("active_committed"), setOf("trip-1"), "trip-1", 0, 10_000))
        assertEquals(CarDuty.End.Done, CarDuty.end(doc("ended_cancelled"), setOf("trip-1"), "trip-1", 0, 10_000))
    }

    @Test
    fun aKeepOrTurnPromptReadsAsTheCarWrites() {
        assertEquals(Notice("Signal left: Elm St", NoticeTone.Ask), CarFeed.signalNotice(doc("active_done_left_prompt")))
        assertEquals(Notice("Signal right: Elm St", NoticeTone.Done), CarFeed.signalNotice(doc("active_done_right_stalk_held")))
        assertEquals(Step.Hold, step("active_done_left_prompt"))
    }
}
