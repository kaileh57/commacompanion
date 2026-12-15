package app.comma.navigation

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.comma.core.Guidance
import app.comma.core.Point
import app.comma.core.RoutePlan
import kotlin.math.abs
import kotlinx.coroutines.android.awaitFrame

/** What the drive screen needs from a map engine: the offline city or Google's streets. */
internal interface Streets {
    fun show(pose: MapPose)
    fun route(plan: RoutePlan)
    fun trail(driven: List<Point>)
    fun locate(point: Point)
}

// The camera settles on a new heading in about a second and never swings faster than a quarter turn a second.
private const val TURN_RATE = 4.0
private const val MAX_TURN = 90.0
private const val MAX_STEP = .05
private const val SETTLED = .01

/** A critically damped spring on a compass direction: it eases into and out of each corner. */
private class Swing {
    var at = Double.NaN
    private var rate = 0.0
    fun toward(target: Double, step: Double): Double {
        if (at.isNaN()) at = target
        val swing = (target - at + 540) % 360 - 180
        rate = (rate + (TURN_RATE * TURN_RATE * swing - 2 * TURN_RATE * rate) * step).coerceIn(-MAX_TURN, MAX_TURN)
        at += rate * step
        if (abs(swing) < SETTLED && abs(rate) < SETTLED) {
            at += swing
            rate = 0.0
        }
        return at
    }
}

/**
 * Hands [show] the car's place on every display frame while the screen is visible; the 300 ms guidance
 * tick alone would move the map in pulses. It runs on the platform frame clock, because Compose's own
 * would never let the UI report idle while driving.
 *
 * The frame [show] gets carries two eased directions: [Guidance.view] is where the camera looks, which leans
 * into a coming turn, and [Guidance.bearing] is where the car points. Both are eased the same way, so a kink
 * in the route's line never twitches the icon against the map.
 */
internal suspend fun followCar(lifecycle: Lifecycle, pace: Int, live: () -> Guidance?, show: (Guidance) -> Unit) =
    lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        val camera = Swing()
        val car = Swing()
        var last = 0L
        var shown: Guidance? = null
        while (true) {
            val time = awaitFrame()
            val g = live() ?: continue
            // A demo drive running ahead of the clock turns its corners that much sooner; so does the camera.
            val step = if (last == 0L) 0.0 else ((time - last) / 1e9).coerceAtMost(MAX_STEP) * pace
            last = time
            // A parked car leaves the camera alone, so the map stops redrawing.
            val next = g.copy(bearing = car.toward(g.bearing, step), view = camera.toward(g.view, step))
            if (next != shown) show(next)
            shown = next
        }
    }

/**
 * Moves the camera from one pose to another over [ms], one display frame at a time. [to] is asked on every
 * frame, so a camera gliding back to a moving car arrives where the car is, not where it was.
 */
internal suspend fun glide(from: MapPose, ms: Int, to: () -> MapPose, show: (MapPose) -> Unit) {
    if (from == to()) return
    val start = awaitFrame()
    do {
        val t = ((awaitFrame() - start) / 1e6 / ms).coerceIn(0.0, 1.0)
        show(from.lerp(to(), t * t * (3 - 2 * t)))
    } while (t < 1.0)
}
