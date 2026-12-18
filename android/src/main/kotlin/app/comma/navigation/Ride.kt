package app.comma.navigation

import androidx.compose.runtime.*
import app.comma.core.*
import app.comma.link.*

/** How long a skip or handback from the car stays on screen. */
private const val NOTICE_MS = 10_000L
/** A car position older than this is not where the car is now. */
private const val POSE_FRESH_MS = 30_000L

/**
 * Where a route for the paired comma starts: the car's own recent position, else the phone's fix when fresh and
 * within 30 m. A start the car finds too far away costs one of its three reroutes, so a vaguer fix waits for the car.
 */
fun carOrigin(): Point? = CarLink.pose.value?.takeIf {
    System.currentTimeMillis() - it.atMs < POSE_FRESH_MS && (it.lat != 0.0 || it.lon != 0.0)
}?.point ?: Whereabouts.precise()

/** The heading to route a new trip from: the car's, while it moves fast enough for its bearing to mean anything. */
fun carHeading(): Int? = CarLink.pose.value?.takeIf { System.currentTimeMillis() - it.atMs < POSE_FRESH_MS }
    ?.let { TurnPilot.heading(it.bearing, it.speed) }

/**
 * What a paired comma says during a trip: the car's state, its lane request, the route's delivery and notices.
 * [car] is null while the comma is out of reach: the phone has no reading of the car to show.
 */
internal class Ride(val car: CarLive?, val lane: LanePrompt?, val handoff: Handoff, val note: String?, val notice: Notice?)

/** Refusals of the phone's own, after it stopped answering the car: they keep Retry on screen. */
private val GAVE_UP = setOf(CarLink.NO_NEW_ROUTE, CarLink.NO_ROUTE)

/** The car's words for why it refused a route, as the driver should read them. */
private fun refusal(cause: String) = when (cause) {
    "farFromCar" -> "Route starts away from the car"
    "startsBehind" -> "Route starts behind the car"
    "provider" -> "Car takes only OSM routes"
    "size" -> "Route too long for the car"
    "abandoned", "stale", "notParent" -> "Car skipped this route"
    "version" -> "Update the comma or this app"
    "dropped" -> "Car no longer has the route"
    "ended" -> "Route ended on the car"
    CarLink.YIELD -> "Comma has its own destination"
    CarLink.NO_NEW_ROUTE -> "No new route"
    CarLink.NO_ROUTE -> CarLink.NO_ROUTE
    else -> "Car refused the route"
}

@Composable
internal fun carRide(trip: Trip): Ride {
    val status by CarLink.status.collectAsState()
    val driving by CarLink.driving.collectAsState()
    val sent by CarLink.delivery.collectAsState()
    val delivery = sent?.takeIf { it.first == trip.carRoute }?.second ?: Delivery.Idle
    val link by CarLink.link.collectAsState()
    val trouble by CarLink.trouble.collectAsState()
    val unreadable by CarLink.unreadable.collectAsState()
    val mine = status?.takeIf { it.drives(trip.carRoute) }
    // Nothing the car said before the link dropped is shown as if it were now.
    val heard = link is Link.Connected
    val car = if (heard) CarFeed.live(mine, driving?.first, driving?.second, CarLink.onroad) else null
    val (handoff, note) = when {
        link is Link.Searching && delivery !is Delivery.Taken -> Handoff.Sending to "Finding comma"
        (link as? Link.Offline)?.foreign == true -> Handoff.Away to "Comma not running TurnPilot"
        // The car keeps driving what it holds; the phone only stops hearing about it.
        link !is Link.Connected -> Handoff.Away to null
        unreadable -> Handoff.Unreadable to "Comma status unreadable: update this app"
        delivery is Delivery.Deferred -> Handoff.Sending to "Waits for the turn"
        // The phone gave up answering the car's request: the car still drives the trip, but Retry is the way on.
        delivery is Delivery.Refused && delivery.cause in GAVE_UP -> Handoff.Failed to refusal(delivery.cause)
        delivery is Delivery.Taken || mine != null -> Handoff.OnCar to null
        delivery is Delivery.Refused -> Handoff.Failed to (trouble ?: refusal(delivery.cause))
        delivery is Delivery.NoAnswer -> Handoff.Failed to "Car did not take the route"
        else -> Handoff.Sending to trouble
    }
    // A passing alert shows from the status write that first carries it, then fades, as the car's own does.
    val alert = (mine ?: status?.takeIf { it.route.state == "rejected" })?.alert?.takeIf { it.text.isNotBlank() }
    var since by remember(trip.carRoute) { mutableStateOf<Pair<NavStatus.Alert, Long>?>(null) }
    LaunchedEffect(alert) { if (alert != null) since = alert to System.currentTimeMillis() }
    val signal = CarFeed.signalNotice(mine)
    // The car's own reason, such as "Turn missed", shows while fresh, then the state it leaves, such as "Rerouting".
    val fresh = since?.takeIf { System.currentTimeMillis() - it.second < NOTICE_MS && it.first == alert }?.first?.text
    // A reroute the phone could not route says why, beside the car's own "Rerouting".
    val stuck = trouble?.takeIf { mine?.route?.state in setOf("rerouting", "suspended") }
    val notice = signal ?: (fresh ?: stuck ?: CarFeed.lasting(mine))?.let(::Notice)
    // A route the car does not hold is said at the top of the screen, where the driver looks, unless the car is
    // asking for a signal; the trip bar keeps the retry.
    if ((handoff == Handoff.Failed || handoff == Handoff.Unreadable) && signal == null) return Ride(car, CarFeed.lane(mine), handoff, null, note?.let(::Notice))
    return Ride(car, CarFeed.lane(mine), handoff, note, notice)
}

/** A paired comma's live state outside a trip, for the garage. */
@Composable
internal fun carLive(): CarLive {
    val status by CarLink.status.collectAsState()
    val driving by CarLink.driving.collectAsState()
    return CarFeed.live(status, driving?.first, driving?.second, CarLink.onroad)
}

/** [carOrigin], read each time the picker opens, when the car's position turns fresh or stale, and at each phone fix
 * while the car has none. */
@Composable
fun carOrigin(open: Boolean, osm: Boolean): Point? {
    // Each pose recomposes; the origin changes only when a fresh one replaces none, so the route is asked once.
    val pose = CarLink.pose.collectAsState().value
    val fresh = pose != null && System.currentTimeMillis() - pose.atMs < POSE_FRESH_MS
    // While the car's own position is fresh, a phone fix changes nothing. Otherwise the origin is keyed on the fix
    // itself, not on its age, so one found stays put while the picker keeps the fix fresh.
    val fix = if (fresh) null else Whereabouts.point to Whereabouts.fixedAt
    return remember(open, osm, fresh, fix) { if (osm) carOrigin() else null }
}
