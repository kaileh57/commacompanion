package app.comma.core

import kotlin.math.*
import kotlinx.serialization.Serializable

/**
 * Local east/north coordinates. [y] is in meters; [x] is in meters at the latitude of the demo city, so
 * a real place anywhere keeps its exact latitude and longitude. The phone and projected surfaces share it.
 */
data class Point(val x: Double, val y: Double) {
    val lat get() = LAT + y / NORTH
    val lon get() = LON + x / EAST
    fun interpolate(other: Point, t: Double) = Point(x + (other.x - x) * t, y + (other.y - y) * t)
    fun bearing(to: Point) = atan2(east(to), to.y - y) * 180 / PI
    fun distance(other: Point) = hypot(east(other), other.y - y)

    /** True meters east to [other]: a degree of longitude narrows away from the equator. */
    private fun east(other: Point) = (other.x - x) * stretch((y + other.y) / 2)

    companion object {
        private const val LAT = 37.7704
        private const val LON = -122.4172
        private const val NORTH = 111_195.0
        private const val EAST = 87_911.0
        private val level = cos(LAT * PI / 180)
        fun at(lat: Double, lon: Double) = Point((lon - LON) * EAST, (lat - LAT) * NORTH)

        /** How wide one unit of [x] really is at [y]. Within the demo city this is 1 to a part in 3,000. */
        fun stretch(y: Double) = cos((LAT + y / NORTH) * PI / 180) / level
    }
}

@Serializable
enum class Turn(val cue: String) { Left("Turn left"), Right("Turn right"), Ahead("Continue"), Arrive("Arrive") }

data class Guidance(
    val position: Point, val bearing: Double, val turn: Turn, val road: String,
    val nextMeters: Int, val remaining: Int, val elapsed: Int, val leg: Int,
    val mph: Int, val secondsLeft: Int, val traveled: Int,
    /** Counts maneuvers, where [leg] counts stretches of the line. [street] is the road under the car. */
    val step: Int = leg, val street: String = road, val spoken: String? = null,
    /** Which way a following camera looks. It leans into a coming turn before the car gets there. */
    val view: Double = bearing,
) {
    val arrived get() = remaining == 0
    val voice get() = when {
        arrived -> "You've arrived at $road."
        spoken != null -> "$spoken."
        turn == Turn.Arrive -> "$road is ahead."
        else -> "${turn.cue} onto $road."
    }
}

/** A maneuver at one vertex of the line: which way, onto which road, and how a map service words it. */
/** A turn still ahead: what to do, onto which road, and how far from the car. */
data class Step(val turn: Turn, val road: String, val meters: Int)

private class Cue(val at: Int, val turn: Turn, val road: String, val spoken: String? = null)

class RoutePlan private constructor(
    val place: Place, val points: List<Point>, private val cues: List<Cue>, first: String, seconds: Int?,
    timed: List<Pair<Int, Int>> = emptyList(),
) {
    private val lengths = points.zipWithNext { a, b -> a.distance(b) }
    private val steps = lengths.runningFold(0.0, Double::plus)
    // A real route is driven at its own average speed, so the countdown matches the service's estimate.
    private val speed = seconds?.let { (steps.last() / it.coerceAtLeast(1)).coerceIn(MIN_SPEED, MAX_SPEED) } ?: SPEED

    /** True when the line follows real streets. Only a real map may show it. */
    val real = seconds != null

    /** True before a destination is picked: the plan only says where the car stands. */
    val idle get() = place.name.isEmpty()
    val meters = steps.last().roundToInt()
    // Where the service timed each stretch, the car keeps that stretch's own speed: quick on a freeway, slow in
    // town. [timed] pairs the last point of a stretch with its seconds.
    private val rates: List<Double>? = if (timed.none { it.second > 0 }) null else MutableList(lengths.size) { speed }.also {
        var from = 0
        timed.forEach { (end, time) ->
            val to = end.coerceIn(from, lengths.size)
            if (time > 0 && to > from) {
                val rate = ((steps[to] - steps[from]) / time).coerceIn(MIN_SPEED, MAX_SPEED)
                for (i in from until to) it[i] = rate
            }
            from = to
        }
    }
    /** Seconds from the start to each point, on a route with timed stretches. */
    private val times = rates?.let { r -> lengths.indices.runningFold(0.0) { t, i -> t + lengths[i] / r[i] } }
    val durationMs = ceil((times?.last() ?: (steps.last() / speed)) * 1000).toLong()

    private fun rate(leg: Int) = rates?.get(leg) ?: speed

    /** Meters along the line after [t] milliseconds. */
    private fun covered(t: Long): Double {
        val times = times ?: return (t * speed / 1000).coerceAtMost(steps.last())
        if (t >= durationMs) return steps.last()
        val found = times.binarySearch(t / 1000.0)
        val i = (if (found >= 0) found else -found - 2).coerceIn(lengths.indices)
        return (steps[i] + (t / 1000.0 - times[i]) * rate(i)).coerceAtMost(steps.last())
    }

    /** The road under each stretch of the line. */
    val streets: List<String> = lengths.indices.map { i -> cues.lastOrNull { it.at in 1..i }?.road ?: first }

    /** The stretch of the line that holds the point [covered] meters along it. */
    private fun leg(covered: Double): Int {
        val found = steps.binarySearch(covered)
        return (if (found >= 0) found else -found - 2).coerceIn(lengths.indices)
    }

    private fun point(covered: Double, i: Int = leg(covered)) =
        points[i].interpolate(points[i + 1], (1 - (steps[i + 1] - covered) / lengths[i]).coerceIn(0.0, 1.0))

    /**
     * Which way the car faces [covered] meters along the line. It looks from a little behind to a
     * little ahead, so the heading starts to turn before a corner and never jumps at one.
     */
    fun heading(covered: Double): Double {
        val from = point((covered - LOOK_BEHIND).coerceAtLeast(0.0))
        val to = point((covered + LOOK_AHEAD).coerceAtMost(steps.last()))
        val i = leg(covered)
        return if (from.distance(to) < MIN_GAP) points[i].bearing(points[i + 1]) else from.bearing(to)
    }

    /**
     * Which way the camera looks [covered] meters along the line: toward the road a few seconds ahead,
     * so a coming turn swings into view early, but never far from the way the car itself faces.
     */
    fun view(covered: Double, heading: Double = heading(covered)): Double {
        val reach = (rate(leg(covered)) * VIEW_SECONDS).coerceIn(VIEW_MIN, VIEW_MAX)
        val from = point(covered)
        val to = point((covered + reach).coerceAtMost(steps.last()))
        if (from.distance(to) < MIN_GAP) return heading
        return heading + ((from.bearing(to) - heading + 540) % 360 - 180).coerceIn(-VIEW_LEAD, VIEW_LEAD)
    }

    fun at(time: Long): Guidance {
        val t = time.coerceIn(0, durationMs)
        val covered = covered(t)
        val mph = if (covered >= steps.last()) 0 else (rate(leg(covered)) * MPH).roundToInt()
        return along(covered, (t / 1000).toInt(), ceil((durationMs - t) / 1000.0).toInt(), mph)
    }

    /** Guidance for a car [covered] meters along the line, as a real car reports it rather than the clock. */
    fun along(covered: Double, elapsed: Int, secondsLeft: Int, mph: Int): Guidance {
        val c = covered.coerceIn(0.0, steps.last())
        val i = leg(c)
        val k = cues.indexOfFirst { it.at > i }
        val cue = cues[k]
        return Guidance(point(c, i), heading(c), cue.turn, cue.road, ceil(steps[cue.at] - c).toInt(),
            ceil(steps.last() - c).toInt(), elapsed, i, mph, secondsLeft, c.roundToInt(), k, streets[i], cue.spoken, view(c))
    }

    /** Seconds the route's own timing leaves after [covered] meters. */
    fun secondsAfter(covered: Double): Int {
        val c = covered.coerceIn(0.0, steps.last())
        val times = times ?: return ceil((steps.last() - c) / speed).toInt()
        val i = leg(c)
        return ceil(times.last() - times[i] - (c - steps[i]) / rate(i)).toInt().coerceAtLeast(0)
    }

    /**
     * How far along the line [p] lies: the nearest point on it within [window] meters of [hint] along the route,
     * so a road that passes near itself never pulls the car back or ahead. Without a hint, the whole line.
     */
    fun project(p: Point, hint: Double? = null, window: Double = PROJECT_WINDOW): Double {
        fun nearest(bounded: Boolean): Pair<Double, Double>? {
            var best: Pair<Double, Double>? = null
            for (i in lengths.indices) {
                if (bounded && hint != null && (steps[i + 1] < hint - window || steps[i] > hint + window)) continue
                val a = points[i]
                val b = points[i + 1]
                // True meters east, so the foot of the perpendicular is right far from the demo city too.
                val k = Point.stretch(a.y)
                val dx = (b.x - a.x) * k
                val dy = b.y - a.y
                val span = dx * dx + dy * dy
                val u = if (span == 0.0) 0.0 else (((p.x - a.x) * k * dx + (p.y - a.y) * dy) / span).coerceIn(0.0, 1.0)
                val dxRaw = b.x - a.x
                val off = Point(a.x + u * dxRaw, a.y + u * dy).distance(p)
                if (best == null || off < best.first) best = off to steps[i] + u * lengths[i]
            }
            return best
        }
        return (nearest(true) ?: nearest(false))?.second ?: 0.0
    }

    /** Every turn still ahead of the car, nearest first, ending with the arrival. */
    fun ahead(g: Guidance) = cues.drop(g.step).map {
        Step(it.turn, it.road, (steps[it.at] - g.traveled).roundToInt().coerceAtLeast(0))
    }

    /** The part of the route already behind the car, ending at its current position. */
    fun driven(g: Guidance) = points.take(g.leg + 1) + g.position

    companion object {
        private const val SPEED = 13.0
        private const val MIN_SPEED = 4.0
        private const val MAX_SPEED = 36.0
        private const val MPH = 2.23694
        private const val MIN_GAP = .5
        // The heading is the line from 5 m behind the car to 20 m ahead of it.
        private const val LOOK_BEHIND = 5.0
        private const val LOOK_AHEAD = 20.0
        // The camera aims at the road five seconds ahead and leans at most 15 degrees off the car. The tilted
        // map draws that as nearly 30 on screen, which shows the turn without swinging the whole view.
        private const val VIEW_SECONDS = 5.0
        private const val VIEW_MIN = 60.0
        private const val VIEW_MAX = 250.0
        const val VIEW_LEAD = 15.0
        /** How far along the route a car can move between two readings of where it is. */
        private const val PROJECT_WINDOW = 400.0

        /** The simulated route for a place, unless a map service supplied the real one. */
        fun of(place: Place, route: Route?): RoutePlan {
            route ?: return forPlace(place)
            val points = mutableListOf<Point>()
            val cues = mutableListOf<Cue>()
            val timed = mutableListOf<Pair<Int, Int>>()
            route.steps.forEach { step ->
                if (points.size > 1) cues.add(Cue(points.lastIndex, step.turn, step.road, step.spoken))
                decodeLine(step.line, step.precision).forEach { if (points.isEmpty() || points.last().distance(it) > MIN_GAP) points.add(it) }
                timed.add(points.lastIndex to step.seconds)
            }
            if (points.size < 2) return forPlace(place)
            val turns = cues.filter { it.at < points.lastIndex }.associateBy { it.at }.values
            return RoutePlan(place, points, turns + Cue(points.lastIndex, Turn.Arrive, place.name),
                route.steps.first().road, route.seconds, timed)
        }

        /** No destination yet: a stub of road under the parked car, so a map has somewhere to look. */
        fun idle(car: Point): RoutePlan {
            val nowhere = Place("", "")
            return RoutePlan(nowhere, listOf(car, Point(car.x, car.y + 1)), listOf(Cue(1, Turn.Arrive, "")), "", null)
        }

        fun forPlace(place: Place): RoutePlan {
            val variant = place.variant.mod(8)
            val east = if (variant in listOf(1, 2, 4, 5)) -1.0 else 1.0
            val y = 320.0 + variant % 3 * 160.0
            val x = east * (480.0 + variant % 4 * 160.0)
            val last = y + 960 + variant * 160
            val points = listOf(Point(0.0, 0.0), Point(0.0, y), Point(x, y), Point(x, last),
                Point(2 * x, last), Point(2 * x, last + 640))
            val streets = listOf("South Van Ness Ave", if (east > 0) "Market Street" else "Mission Street",
                "Franklin Street", "California Street", place.detail)
            val cues = (1 until points.lastIndex).map { j ->
                val delta = (points[j].bearing(points[j + 1]) - points[j - 1].bearing(points[j]) + 540) % 360 - 180
                Cue(j, if (abs(delta) < 25) Turn.Ahead else if (delta > 0) Turn.Right else Turn.Left, streets[j])
            }
            return RoutePlan(place, points, cues + Cue(points.lastIndex, Turn.Arrive, place.name), streets[0], null)
        }
    }
}

/**
 * One reversible playhead. The car turns until it is seen from behind and lies flat in the map's plane,
 * then the heading marker replaces it.
 */
data class NavDropInTransitionState(val progress: Float) {
    private fun window(start: Float, end: Float) = ((progress - start) / (end - start)).coerceIn(0f, 1f)
    private fun curve(start: Float, end: Float) = window(start, end).let { it * it * (3f - 2f * it) }

    // Zero velocity and acceleration at both ends, so the car never jerks on takeoff or touchdown.
    private val glide get() = window(TAKEOFF, LANDING).toDouble().let { it * it * it * (it * (it * 6 - 15) + 10) }
        .toFloat().coerceIn(0f, 1f)

    // Most of the turn happens right after takeoff; the car then holds its heading while it lands.
    private val turn get() = window(TAKEOFF, LANDING).toDouble().let { it * it * (3 - 2 * it) }
        .let { 1 - (1 - it) * (1 - it) * (1 - it) }.toFloat().coerceIn(0f, 1f)

    val lift get() = curve(0f, .16f)
    val expansion get() = curve(.02f, .74f)
    val orbit get() = turn
    val descent get() = glide
    val scale get() = 1f - .82f * glide
    // The camera ends as far above the car's ground as the map camera is above the streets.
    val pitch get() = REST_PITCH + (90f - MAP_TILT - REST_PITCH) * turn
    val yaw get() = REST_YAW + (REAR_YAW - REST_YAW) * turn
    val puck get() = curve(.69f, LANDING)
    val ripple get() = curve(LANDING, 1f)

    companion object {
        const val LANDING = .8f
        const val DURATION_MS = 1800
        private const val TAKEOFF = .04f
        /** Degrees the driving map leans back from straight down. */
        const val MAP_TILT = 48f
        private const val REST_YAW = -38f
        private const val REAR_YAW = 90f
        private const val REST_PITCH = 12f
    }
}
