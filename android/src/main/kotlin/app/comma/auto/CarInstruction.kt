package app.comma.auto

import androidx.car.app.model.*
import androidx.car.app.navigation.model.*
import app.comma.core.Guidance
import app.comma.core.Trip as ActiveTrip
import app.comma.core.Turn
import java.time.ZonedDateTime

internal class CarInstruction(active: ActiveTrip, g: Guidance, private val metric: Boolean) {
    private fun distance(meters: Int): Distance = when {
        metric -> Distance.create(meters.toDouble(), Distance.UNIT_METERS)
        meters < 250 -> Distance.create(meters * 3.28084, Distance.UNIT_FEET)
        else -> Distance.create(meters / 1609.344, Distance.UNIT_MILES_P1)
    }

    private fun estimate(meters: Int, seconds: Int) =
        TravelEstimate.Builder(distance(meters), ZonedDateTime.now().plusSeconds(seconds.toLong()))
            .setRemainingTimeSeconds(seconds.toLong()).build()

    private val step = Step.Builder(g.road).setRoad(g.road).setManeuver(Maneuver.Builder(when (g.turn) {
        Turn.Right -> Maneuver.TYPE_TURN_NORMAL_RIGHT
        Turn.Left -> Maneuver.TYPE_TURN_NORMAL_LEFT
        Turn.Ahead -> Maneuver.TYPE_STRAIGHT
        Turn.Arrive -> Maneuver.TYPE_DESTINATION
    }).build()).build()
    private val destination = estimate(g.remaining, g.secondsLeft)
    private val info = RoutingInfo.Builder().setCurrentStep(step, distance(g.nextMeters)).build()
    val trip: Trip = Trip.Builder()
        .addDestination(Destination.Builder().setName(active.destination.name).build(), destination)
        .addStep(step, estimate(g.nextMeters, g.nextMeters / 13))
        .setCurrentRoad(g.street).build()

    fun template(voice: Boolean, toggle: () -> Unit, end: () -> Unit): NavigationTemplate {
        val controls = ActionStrip.Builder()
            .addAction(Action.Builder().setTitle(if (voice) "Mute" else "Unmute").setOnClickListener(toggle).build())
            .addAction(Action.Builder().setTitle("End").setOnClickListener(end).build()).build()
        return NavigationTemplate.Builder().setNavigationInfo(info)
            .setDestinationTravelEstimate(destination).setActionStrip(controls).build()
    }
}
