package app.comma.core

/**
 * What the link owes the car outside a phone trip (`CONTRACT.md`, Shape 5 and Reroute handshake), decided from the
 * car's status alone so the golden status documents can test it: ending a trip the driver ended, routing to a
 * destination the car has from elsewhere, and rerouting the routes the link sent it that way.
 */
object CarDuty {
    /** How soon a cancel the car still shows no sign of is written again. */
    const val CANCEL_AGAIN_MS = 3_000L
    /** How long a route just sent may take to show as waiting; a cancel then would drop it unseen. */
    const val SEND_SETTLE_MS = 5_000L
    /** Faster than this, a car at the very spot of its last fix is the comma repeating a fix it has lost. */
    const val MOVING_MPS = 1.0
    /** Each refused answer is spoken on the car, so one request is answered at most this many times. */
    const val ANSWER_TRIES = 3
    /** A moving car is routed from the phone's fix only when the fix is this fresh. */
    const val MOVING_FIX_MS = 5_000L

    private val live = setOf("active", "held", "rerouting", "suspended", "replace_pending", "pending")

    sealed interface End {
        /** Write a cancel naming [id]. */
        data class Cancel(val id: String) : End
        /** The car holds nothing of the ended trip: the End is done. */
        data object Done : End
        data object Wait : End
    }

    /**
     * The next step of an End: [ids] are every route the ended trip sent, [to] the id last cancelled (null before the
     * first cancel) and [at] when. [sentAt] is when the phone last sent the car a route.
     */
    fun end(status: NavStatus?, ids: Set<String>, to: String?, at: Long, now: Long, sentAt: Long = 0): End {
        val r = status?.route ?: return End.Wait
        val target = listOfNotNull(status.held, r.waiting, r.id?.takeIf { r.state in live }).firstOrNull { it in ids }
        // A route the ended trip never sent, waiting behind the car's turn, replaces the ended route once the turn
        // winds down. A cancel now would drop it, as the car drops a waiting document with any cancel. If the car
        // drops it instead (a reroute during the wind-down), the ended route is cancelled again.
        val replacing = to != null && r.waiting != null && r.waiting !in ids
        return when {
            target == null -> if (to != null) End.Done else End.Wait
            replacing -> End.Wait
            // The next trip's route may be on its way, not yet shown waiting: cancelling again now would drop it.
            target == to && now - sentAt < SEND_SETTLE_MS -> End.Wait
            target != to || now - at > CANCEL_AGAIN_MS -> End.Cancel(target)
            else -> End.Wait
        }
    }

    /**
     * A route the phone sent while it had no trip of its own, the request it answered, when, and how many answers that
     * request has had.
     */
    data class Answered(val id: String, val key: Pair<Long, Long>, val at: Long, val tries: Int = 1)

    /**
     * The car's open request for a route to a destination it has from elsewhere, such as comma connect's, when the
     * phone should route there now, or null. Only while no phone trip or End is under way.
     */
    fun destination(status: NavStatus?, answered: Answered?, now: Long): RouteAsk? {
        val ask = RouteAsk.of(status)?.takeIf { it.kind == "route" && it.destination != null } ?: return null
        return again(status!!, ask, answered, now)
    }

    /**
     * The car's open reroute of a route in [owned], the routes the link sent with no phone trip behind them, or null.
     * No trip answers these, so the link does, to the destination it routed to.
     */
    fun reroute(status: NavStatus?, owned: Set<String>, answered: Answered?, now: Long): RouteAsk? {
        val ask = RouteAsk.of(status)?.takeIf { it.kind == "reroute" } ?: return null
        if (status!!.held !in owned) return null
        return again(status, ask, answered, now)
    }

    /**
     * [ask] unless the car took an answer to it, or an answer sent is still on its way. An answer is sent again only
     * once the car refuses it, or shows no sign of it for [RouteDuty.ANSWER_MS], and at most [ANSWER_TRIES] times.
     */
    private fun again(s: NavStatus, ask: RouteAsk, answered: Answered?, now: Long): RouteAsk? {
        val r = s.route
        if (r.answers == ask.seq) return null
        if (answered == null || answered.key != ask.key) return ask
        if (answered.tries >= ANSWER_TRIES) return null
        val refused = r.id == answered.id && r.state == "rejected"
        val seen = answered.id == r.id || answered.id == r.waiting || answered.id == r.running
        return ask.takeIf { refused || !seen && now - answered.at >= RouteDuty.ANSWER_MS }
    }

    /**
     * The car's pose from a fix it reports. The comma resends its last fix after losing it, in a tunnel say: a moving
     * car at the very spot of its last fix keeps that fix's time, and so does every repeat after, a stop included,
     * until the fix moves. So a lost fix goes stale as it should.
     */
    fun pose(last: CarPose?, lat: Double, lon: Double, bearing: Double?, speed: Double, now: Long): CarPose {
        val same = last != null && last.lat == lat && last.lon == lon
        return if (same && (speed > MOVING_MPS || last!!.lost)) last!!.copy(bearing = bearing, speed = speed, lost = true)
        else CarPose(lat, lon, bearing, speed, now)
    }

    /** Whether the phone's fix, [ageMs] old, may stand for where the car is: a moving car leaves it behind fast. */
    fun phoneFix(ageMs: Long, carMoving: Boolean) = !carMoving || ageMs <= MOVING_FIX_MS
}
