package app.comma.core

import kotlin.math.roundToInt

/**
 * Where the car is by its own GPS, from the link's `trip` telemetry. [speed] is m/s. [atMs] is when the car was there;
 * [lost] marks a fix the comma keeps repeating after losing it.
 */
data class CarPose(val lat: Double, val lon: Double, val bearing: Double?, val speed: Double, val atMs: Long,
                   val lost: Boolean = false) {
    val point get() = Point.at(lat, lon)
}

/**
 * A real comma's readings, turned into what the drive screen shows. The demo car ([DemoCar]) derives the same
 * things from the clock; a paired car never goes through it.
 */
object CarFeed {
    private const val MPH = 2.23694
    /** Between two readings the car is carried forward at its speed, for at most this long. */
    private const val CARRY_MS = 2_000L

    /** The `driving` topic's word for who drives: sunnypilot's `engagement_status`. */
    fun pilot(word: String?, onroad: Boolean) = when (word) {
        "engaged", "lat_only", "long_only" -> Pilot.Engaged
        "override" -> Pilot.Overriding
        else -> if (onroad) Pilot.Ready else Pilot.Off
    }

    /** The car's turn-signal prompt in its own words, only while it still asks: a late one is past answering. */
    fun signal(status: NavStatus?) = status?.next?.signal?.takeIf { it.state == "wanted" && it.text.isNotBlank() }?.text

    /** The prompt as the trip screen shows it: asking, confirmed by the stalk, or missed at turn-in. */
    fun signalNotice(status: NavStatus?): Notice? {
        val s = status?.next?.signal?.takeIf { it.text.isNotBlank() } ?: return null
        return when (s.state) {
            "wanted" -> Notice(s.text, NoticeTone.Ask)
            "on" -> Notice(s.text, NoticeTone.Done)
            "late" -> Notice(if (s.road.isBlank()) "Turned without signal" else "Turned without signal: ${s.road}", NoticeTone.Missed)
            else -> null
        }
    }

    /**
     * What stays on screen while it lasts, unlike a passing alert: the car not steering the turns, guidance paused,
     * or a new route held for the turn. Null while the car drives the route as sent.
     */
    fun lasting(status: NavStatus?): String? {
        val r = status?.route ?: return null
        return when {
            r.state == "suspended" -> when (r.reason) {
                "gpsLost" -> "Navigation paused: GPS lost"
                "noNewRoute" -> "No new route"
                "phoneLost" -> "Navigation paused: phone not connected"
                else -> "Navigation paused"
            }
            r.waiting != null || r.state == "replace_pending" -> "New route waits for the turn to finish"
            r.state == "rerouting" -> "Rerouting"
            status.next?.phase == "manual" -> "Turn ahead: you take it"
            r.turns == "driver" -> "You take the turns"
            else -> null
        }
    }

    fun side(word: String?) = when (word?.lowercase()) {
        "left" -> Side.Left
        "right" -> Side.Right
        else -> null
    }

    fun live(status: NavStatus?, engagement: String?, speed: Double?, onroad: Boolean): CarLive {
        val car = status?.car
        val stage = when (status?.lane?.stage) {
            "Waiting" -> LaneStage.Waiting
            "Changing" -> LaneStage.Changing
            else -> LaneStage.Off
        }
        return CarLive(onroad, pilot(engagement, onroad), ((speed ?: 0.0) * MPH).roundToInt(), side(car?.blinker),
            side(car?.blindSpot), stage, car?.laneTimer ?: 0)
    }

    /**
     * What to tell the driver about the lane the route wants. The comma cannot work this car's signals, so every
     * change starts with the driver's stalk: the prompt asks for it, then mirrors what the car does.
     */
    fun lane(status: NavStatus?): LanePrompt? {
        val need = side(status?.lane?.need) ?: return null
        val car = status?.car
        val blinker = side(car?.blinker)
        val timer = car?.laneTimer ?: 0
        return when {
            status?.lane?.stage == "Changing" -> LanePrompt.Changing(need)
            timer < 0 -> LanePrompt.Keep(need)
            blinker == need && side(car?.blindSpot) == need -> LanePrompt.Blocked(need)
            blinker == need -> LanePrompt.Waiting(need)
            else -> LanePrompt.Signal(need)
        }
    }

    /**
     * Where along [plan] the car is at [now]: its last fix projected onto the line, carried forward at its speed
     * until the next one. Without a fix, the car's own progress report. [hint] is the last answer.
     */
    fun covered(plan: RoutePlan, pose: CarPose?, status: NavStatus?, hint: Double?, now: Long): Double {
        if (pose == null) return status?.progress?.s ?: hint ?: 0.0
        val carried = pose.speed * (now - pose.atMs).coerceIn(0, CARRY_MS) / 1000.0
        return plan.project(pose.point, hint) + carried
    }

    fun guidance(plan: RoutePlan, covered: Double, started: Long, now: Long, speed: Double?, arrived: Boolean): Guidance {
        val at = if (arrived) Double.MAX_VALUE else covered
        val mph = if (arrived) 0 else ((speed ?: 0.0) * MPH).roundToInt()
        return plan.along(at, ((now - started) / 1000).toInt().coerceAtLeast(0), plan.secondsAfter(at), mph)
    }
}

/** How a trip notice reads: the car asks for something, the driver did it, or the moment passed. */
enum class NoticeTone { Ask, Done, Missed }

data class Notice(val text: String, val tone: NoticeTone = NoticeTone.Ask)
