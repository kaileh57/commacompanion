package app.comma.core

/**
 * What the link owes the car outside a phone trip (`CONTRACT.md`, Shape 5 and Reroute handshake), decided from the
 * car's status alone so the golden status documents can test it: ending a trip the driver ended, and routing to a
 * destination the car has from elsewhere.
 */
object CarDuty {
    /** How soon a cancel the car still shows no sign of is written again. */
    const val CANCEL_AGAIN_MS = 3_000L
    /** Faster than this, a car at the very spot of its last fix is the comma repeating a fix it has lost. */
    const val MOVING_MPS = 1.0

    private val live = setOf("active", "held", "rerouting", "suspended", "replace_pending", "pending")

    sealed interface End {
        /** Write a cancel naming [id]. */
        data class Cancel(val id: String) : End
        /** The car holds nothing of the ended trip, or a newer route waits to replace it: the End is done. */
        data object Done : End
        data object Wait : End
    }

    /**
     * The next step of an End: [ids] are every route the ended trip sent, [to] the id last cancelled (null before the
     * first cancel) and [at] when.
     */
    fun end(status: NavStatus?, ids: Set<String>, to: String?, at: Long, now: Long): End {
        val r = status?.route ?: return End.Wait
        val target = listOfNotNull(status.held, r.waiting, r.id?.takeIf { r.state in live }).firstOrNull { it in ids }
        // A route the ended trip never sent, waiting behind the car's turn, replaces the ended route once the turn
        // winds down. A cancel now would drop it, as the car drops a waiting document with any cancel.
        val replaced = to != null && r.waiting != null && r.waiting !in ids
        return when {
            target == null || replaced -> if (to != null) End.Done else End.Wait
            target != to || now - at > CANCEL_AGAIN_MS -> End.Cancel(target)
            else -> End.Wait
        }
    }

    /** A route the phone sent to a destination the car had from elsewhere, the request it answered, and when. */
    data class Answered(val id: String, val key: Pair<Long, Long>, val at: Long)

    /**
     * The car's open request for a route to a destination it has from elsewhere, such as comma connect's, when the
     * phone should route there now, or null. Only while no phone trip or End is under way. An answer sent once is
     * sent again only once the car refuses it, or shows no sign of it for [RouteDuty.ANSWER_MS].
     */
    fun destination(status: NavStatus?, answered: Answered?, now: Long): RouteAsk? {
        val s = status ?: return null
        val ask = RouteAsk.of(s)?.takeIf { it.kind == "route" && it.destination != null } ?: return null
        val r = s.route
        if (r.answers == ask.seq) return null
        if (answered == null || answered.key != ask.key) return ask
        val refused = r.id == answered.id && r.state == "rejected"
        val seen = answered.id == r.id || answered.id == r.waiting || answered.id == r.running
        return ask.takeIf { refused || !seen && now - answered.at >= RouteDuty.ANSWER_MS }
    }

    /**
     * When the car was at the fix it reports. The comma resends its last fix after losing it, in a tunnel say: a moving
     * car at the very spot of its last fix keeps that fix's time, so the fix goes stale as it should.
     */
    fun fixedAt(last: CarPose?, lat: Double, lon: Double, speed: Double, now: Long) =
        if (last != null && last.lat == lat && last.lon == lon && speed > MOVING_MPS) last.atMs else now
}
