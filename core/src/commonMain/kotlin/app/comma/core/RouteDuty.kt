package app.comma.core

import kotlinx.serialization.Serializable

/**
 * The phone's half of TurnPilot's route handshake (`CONTRACT.md`, handshake rules), decided from the car's status
 * and the trip's own memory alone, so the golden status documents can test it. The link does what it says.
 */
object RouteDuty {
    /** The car drops a parked route this long after its last activity, and a comma restart forgets it. */
    const val EXPIRE_MS = 30 * 60_000L
    /** How long a reroute answer may go unnamed by status, and not waiting for a turn, before it is routed again. */
    const val ANSWER_MS = 15_000L
    /** Within this distance of the destination, a route the car forgot over a restart is taken as finished. */
    const val NEAR_END_M = 300.0

    /** What the trip remembers about the routes it sent. The link keeps it across app restarts. */
    @Serializable
    data class Memory(
        /** Every route id this trip sent the car. */
        val sent: Set<String> = emptySet(),
        /** A reroute answer sent and not yet driven, with the request it answers and when it went. */
        val pending: String? = null,
        val pendingKey: Pair<Long, Long>? = null,
        val pendingAt: Long = 0,
        /** The trip's route went out on this connection, or the car refused it: neither is sent again unasked. */
        val sentHere: Boolean = false,
        val refused: Boolean = false,
        /** When a status last showed the car holding the trip's route, or 0 if none ever did. */
        val heldAt: Long = 0,
        /** The navd boot that last held it: another boot without it means the car restarted and forgot it. */
        val heldBoot: String? = null,
        /** Requests answered and driven, by (seq, since_ms). */
        val answered: Set<Pair<Long, Long>> = emptySet(),
        /** The car said the trip's route arrived: once the car lets it go, the trip is over, never resent. */
        val arrived: Boolean = false,
        /** The driver chose Retry over a destination the comma has from elsewhere. */
        val forced: Boolean = false,
    )

    sealed interface Step {
        /** The car finished or ended the trip's route: the trip ends on the phone too, with the car's [words]. */
        data class Finish(val words: String?) : Step
        /** The car drives the trip's reroute answer [id]: the trip follows it. */
        data class Adopt(val id: String) : Step
        /** The car refused the reroute answer [id]; the request stays open, so it is routed again. */
        data class AnswerRefused(val id: String, val cause: String) : Step
        /** The car asks for a route: route from its pose and answer. */
        data object Answer : Step
        /** The car does not hold the trip's route: send it. */
        data object Send : Step
        /** The car held the route once and has since dropped it; only the driver sends it again. */
        data object Dropped : Step
        /** The comma has a destination from elsewhere, such as comma connect: the trip does not write over it. */
        data object Yield : Step
        /** The car drives the trip's route. */
        data object Hold : Step
        data object Wait : Step
    }

    /**
     * [lastHeld] is the route the car was last seen driving, for the refusal display of a car that does not yet
     * report route.running. [nearEnd] is true while the car is within [NEAR_END_M] of the trip's destination.
     */
    fun step(carRoute: String, status: NavStatus?, m: Memory, now: Long, lastHeld: String? = null,
             nearEnd: Boolean = false): Step {
        val s = status ?: return Step.Wait
        val r = s.route
        val ours = m.sent + carRoute + listOfNotNull(m.pending)
        // A route of this trip that the car finished or ended is never sent again: a restart would take it.
        if (r.id != null && r.id in ours) {
            if (r.state == "ended") return Step.Finish(ended(r.reason))
            if (r.state == "arrived") return if (s.progress == null || !r.executable) Step.Finish(null) else Step.Hold
        }
        val held = s.held ?: lastHeld?.takeIf { r.state == "rejected" }
        m.pending?.let { p ->
            if (held == p) return Step.Adopt(p)
            if (r.id == p && r.state == "rejected") return Step.AnswerRefused(p, r.reason ?: "unknown")
        }
        // An earlier answer the car took after the phone moved on, or lost track of over a restart.
        if (held != null && held != carRoute && held in m.sent && held !in s.abandoned) return Step.Adopt(held)
        val ask = RouteAsk.of(s)
        if (ask != null && ask.kind == "reroute" && r.answers != ask.seq && ask.key !in m.answered &&
            held != null && (held == carRoute || held == m.pending)) {
            val waiting = m.pending != null && m.pendingKey == ask.key && (r.waiting == m.pending || now - m.pendingAt < ANSWER_MS)
            return if (waiting) Step.Wait else Step.Answer
        }
        if (held == carRoute) return Step.Hold
        if (m.arrived) return Step.Finish(null)
        if (!m.forced && (ask?.kind == "route" || r.state == "pending") && r.id !in ours) return Step.Yield
        // While the car shows its refusal of some other document, it still drives what it held.
        if (r.state == "rejected" && r.id != carRoute && (r.running != null || s.progress != null || s.next != null)) return Step.Wait
        if (r.state == "rejected" || r.waiting == carRoute || carRoute in s.abandoned || m.refused || m.sentHere) return Step.Wait
        if (m.heldAt > 0) {
            if (now - m.heldAt > EXPIRE_MS) return Step.Dropped
            // A restart forgets a route the phone may never have seen end: resend only to a car on its way.
            if (m.heldBoot != null && s.boot != m.heldBoot) return if (s.onroad && !nearEnd) Step.Send else Step.Dropped
        }
        return Step.Send
    }

    /** The car's reason for ending a route, as the driver reads it. */
    fun ended(reason: String?) = when (reason) {
        "cancelled", "clearNavDestination" -> "Route cancelled on the comma"
        "expired" -> "Route expired on the comma"
        "repeatedReroutes" -> "Navigation ended: repeated reroutes"
        else -> "Navigation ended on the car"
    }
}
