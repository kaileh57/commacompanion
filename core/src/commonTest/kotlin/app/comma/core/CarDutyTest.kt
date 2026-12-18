package app.comma.core

import app.comma.core.CarDuty.End
import kotlin.test.*

/** Ending a trip on the car, answering a destination from elsewhere, and dating the car's fix. */
class CarDutyTest {
    private val now = 1_765_900_100_000L

    private fun status(id: String?, state: String, running: String? = null, waiting: String? = null,
                       answers: Long? = null, request: NavStatus.Request? = null) =
        NavStatus(v = 1, boot = "b", seq = 2, onroad = true, request = request,
            route = NavStatus.RouteStatus(id, state, answers = answers, running = running, waiting = waiting))

    private val ended = setOf("trip-1")

    @Test
    fun anEndCancelsTheRouteTheCarDrivesAndRepeatsOnlyAfterAPause() {
        val s = status("trip-1", "active", running = "trip-1")
        assertEquals(End.Cancel("trip-1"), CarDuty.end(s, ended, null, 0, now))
        assertEquals(End.Wait, CarDuty.end(s, ended, "trip-1", now - 1_000, now))
        assertEquals(End.Cancel("trip-1"), CarDuty.end(s, ended, "trip-1", now - CarDuty.CANCEL_AGAIN_MS - 1, now))
    }

    @Test
    fun anEndIsDoneOnceTheCarHoldsNothingOfTheTrip() {
        assertEquals(End.Done, CarDuty.end(status("trip-1", "ended"), ended, "trip-1", now, now))
        // Before any cancel went out, a car that shows nothing yet is waited on.
        assertEquals(End.Wait, CarDuty.end(status(null, "idle"), ended, null, 0, now))
    }

    @Test
    fun aNewTripsRouteWaitingBehindTheTurnIsNeverCancelled() {
        // The ended route still runs through a committed turn, and the next trip's route waits to replace it.
        val s = status("trip-1", "replace_pending", running = "trip-1", waiting = "trip-2")
        assertEquals(End.Wait, CarDuty.end(s, ended, "trip-1", now - CarDuty.CANCEL_AGAIN_MS - 1, now))
        // Once it takes over, the ended route is gone and the End is done.
        assertEquals(End.Done, CarDuty.end(status("trip-2", "active", running = "trip-2"), ended, "trip-1", 0, now))
        // A waiting route of the ended trip itself is still cancelled.
        assertEquals(End.Cancel("trip-1"), CarDuty.end(s, setOf("trip-1", "trip-2"), "trip-1", 0, now))
    }

    @Test
    fun anEndedRouteIsCancelledAgainIfTheNextTripsRouteIsDropped() {
        // A reroute during the wind-down drops the waiting route: the ended route runs on, rerouting.
        val s = status("trip-1", "rerouting", running = "trip-1")
        assertEquals(End.Cancel("trip-1"), CarDuty.end(s, ended, "trip-1", now - CarDuty.CANCEL_AGAIN_MS - 1, now))
    }

    @Test
    fun aRouteJustSentIsNotOvertakenByARepeatedCancel() {
        // The next trip's route went out a second ago and the car has not shown it waiting yet.
        val s = status("trip-1", "active", running = "trip-1")
        val due = now - CarDuty.CANCEL_AGAIN_MS - 1
        assertEquals(End.Wait, CarDuty.end(s, ended, "trip-1", due, now, sentAt = now - 1_000))
        assertEquals(End.Cancel("trip-1"), CarDuty.end(s, ended, "trip-1", due, now, sentAt = now - CarDuty.SEND_SETTLE_MS))
        // The first cancel of an End never waits.
        assertEquals(End.Cancel("trip-1"), CarDuty.end(s, ended, null, 0, now, sentAt = now - 1_000))
    }

    private val connect = NavStatus.Request(seq = 3, kind = "route", sinceMs = 50, pose = NavStatus.Pose(33.0, -96.7),
        destination = NavStatus.Destination(33.1, -96.8))

    @Test
    fun aDestinationFromElsewhereIsAnsweredOnce() {
        val s = status("dest-1", "pending", request = connect)
        val ask = CarDuty.destination(s, null, now)!!
        assertEquals(3L, ask.seq)
        val sent = CarDuty.Answered("cc-1", ask.key, now)
        assertNull(CarDuty.destination(s, sent, now + 1_000), "answered, and the car has had no time to read it")
        assertNull(CarDuty.destination(status("cc-1", "active", running = "cc-1", answers = 3, request = connect), sent, now))
        assertNull(CarDuty.destination(status("cc-1", "active", running = "cc-1", request = connect), sent,
            now + RouteDuty.ANSWER_MS * 2), "the car drives it")
    }

    @Test
    fun aRefusedOrUnseenAnswerIsRoutedAgain() {
        val sent = CarDuty.Answered("cc-1", 3L to 50L, now)
        assertNotNull(CarDuty.destination(status("cc-1", "rejected", request = connect), sent, now + 1_000))
        assertNotNull(CarDuty.destination(status("dest-1", "pending", request = connect), sent, now + RouteDuty.ANSWER_MS))
        // A new request is a new question.
        assertNotNull(CarDuty.destination(status("dest-1", "pending", request = connect.copy(seq = 4)), sent, now))
    }

    @Test
    fun aRequestIsAnsweredAtMostThreeTimes() {
        val refused = status("cc-3", "rejected", request = connect)
        assertNotNull(CarDuty.destination(refused, CarDuty.Answered("cc-3", 3L to 50L, now, tries = 2), now))
        assertNull(CarDuty.destination(refused, CarDuty.Answered("cc-3", 3L to 50L, now, tries = CarDuty.ANSWER_TRIES), now))
    }

    @Test
    fun theLinkReroutesTheRoutesItOwns() {
        val reroute = connect.copy(seq = 5, kind = "reroute", destination = null)
        val s = status("cc-1", "rerouting", running = "cc-1", request = reroute)
        assertEquals(5L, CarDuty.reroute(s, setOf("cc-1"), null, now)?.seq)
        // A trip's route is the trip's to reroute, and a destination request is no reroute.
        assertNull(CarDuty.reroute(s, setOf("cc-9"), null, now))
        assertNull(CarDuty.reroute(status("dest-1", "pending", request = connect), setOf("dest-1"), null, now))
        val sent = CarDuty.Answered("cc-2", 5L to 50L, now)
        assertNull(CarDuty.reroute(s, setOf("cc-1", "cc-2"), sent, now + 1_000))
        assertNull(CarDuty.reroute(status("cc-2", "active", running = "cc-2", answers = 5, request = reroute),
            setOf("cc-1", "cc-2"), sent, now + 1_000))
    }

    @Test
    fun commaConnectsNamelessDestinationReads() {
        // comma connect's destination has no name, and a car with no fix sends no pose.
        val s = NavStatus.parse("""{"v":1,"boot":"b","seq":2,"route":{"id":"dest-1","state":"pending"},
            "request":{"seq":3,"kind":"route","since_ms":50,"destination":{"lat":33.1,"lon":-96.8,"name":null}}}""")
        val ask = CarDuty.destination(s, null, now)
        assertEquals(NavStatus.Destination(33.1, -96.8, ""), ask?.destination)
        assertNull(ask?.pose)
    }

    @Test
    fun aRerouteIsNoDestinationRequest() {
        val reroute = connect.copy(kind = "reroute", destination = null)
        assertNull(CarDuty.destination(status("trip-1", "rerouting", running = "trip-1", request = reroute), null, now))
        assertNull(CarDuty.destination(null, null, now))
    }

    @Test
    fun aRepeatedFixFromAMovingCarKeepsItsTime() {
        val last = CarPose(33.0, -96.7, 90.0, 12.0, now - 5_000)
        val lost = CarDuty.pose(last, 33.0, -96.7, 90.0, 12.0, now)
        assertEquals(now - 5_000, lost.atMs)
        assertTrue(lost.lost)
        // A car standing still really is where it was, and a new spot is a new fix.
        assertEquals(now, CarDuty.pose(last, 33.0, -96.7, null, 0.0, now).atMs)
        assertEquals(now, CarDuty.pose(last, 33.0001, -96.7, 90.0, 12.0, now).atMs)
        assertEquals(now, CarDuty.pose(null, 33.0, -96.7, 90.0, 12.0, now).atMs)
    }

    @Test
    fun aFixLostWhileMovingStaysStaleThroughAStop() {
        val lost = CarPose(33.0, -96.7, 90.0, 0.5, now - 5_000, lost = true)
        assertEquals(now - 5_000, CarDuty.pose(lost, 33.0, -96.7, null, 0.0, now).atMs)
        // The fix moving again is a fix again.
        val back = CarDuty.pose(lost, 33.001, -96.7, 90.0, 8.0, now)
        assertEquals(now, back.atMs)
        assertFalse(back.lost)
    }

    @Test
    fun aMovingCarIsRoutedOnlyFromAFreshPhoneFix() {
        assertTrue(CarDuty.phoneFix(50_000, carMoving = false))
        assertFalse(CarDuty.phoneFix(10_000, carMoving = true))
        assertTrue(CarDuty.phoneFix(CarDuty.MOVING_FIX_MS, carMoving = true))
    }
}
