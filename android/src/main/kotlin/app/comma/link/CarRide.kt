package app.comma.link

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.comma.core.*

/**
 * Guidance for a trip on a paired comma, from the car's own readings: its GPS fix projected onto the route it was
 * sent, carried forward at its speed between fixes. A demo trip still runs on the clock.
 */
object CarRide {
    private const val FRESH_MS = 3_000L
    private var hint: Pair<String, Double>? = null

    @Synchronized
    fun frame(trip: Trip, now: Long): Guidance {
        val id = trip.carRoute ?: return trip.frame(now)
        val status = CarLink.status.value?.takeIf { it.drives(id) }
        val pose = CarLink.pose.value?.takeIf { now - it.atMs < FRESH_MS * 10 }
        val covered = CarFeed.covered(trip.plan, pose, status, hint?.takeIf { it.first == id }?.second, now)
        hint = id to covered
        val speed = CarLink.driving.value?.takeIf { now - it.third < FRESH_MS }?.second ?: pose?.speed
        return CarFeed.guidance(trip.plan, covered, trip.started, now, speed, status?.route?.state == "arrived")
    }

    /** Meters the car covered on this trip's route, for the drive history. */
    @Synchronized
    fun traveled(trip: Trip) = hint?.takeIf { it.first == trip.carRoute }?.second?.toInt()
}

/** The paired comma's link in a few words, for the garage. */
@androidx.compose.runtime.Composable
fun reach(): String {
    val link by CarLink.link.collectAsState()
    return when (val l = link) {
        is Link.Connected -> "Connected"
        is Link.Searching -> "Looking for the comma"
        is Link.Offline -> if (l.foreign) "Not running TurnPilot" else "Not in reach"
        Link.NeedsPermission -> "Allow Nearby devices"
        Link.Unpaired -> "Not paired"
    }
}
