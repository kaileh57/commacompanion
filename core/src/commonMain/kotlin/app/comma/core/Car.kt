package app.comma.core

/**
 * What the car says about itself right now. Live and never saved: a real device streams it, and the
 * demo derives it from the clock. It is independent of a ride: openpilot can be engaged with no
 * destination, and a ride can run with the driver steering.
 */
enum class Pilot(val label: String) { Off("Parked"), Ready("Manual"), Engaged("Engaged"), Overriding("Overriding") }

enum class Side(val word: String) { Left("left"), Right("right") }

/** The car's own lane-change stage: `drivingModelData.meta.laneChangeState`. */
enum class LaneStage { Off, Waiting, Changing }

data class CarLive(
    /** `deviceState.started`. */
    val onroad: Boolean = false,
    /** `selfdriveState.state`: enabled is Engaged, overriding is Overriding. */
    val pilot: Pilot = Pilot.Off,
    val mph: Int = 0,
    /** `carState.leftBlinker` / `rightBlinker`. */
    val blinker: Side? = null,
    /** `carState.leftBlindspot` / `rightBlindspot`. */
    val blindSpot: Side? = null,
    val lane: LaneStage = LaneStage.Off,
    /** `AutoLaneChangeTimer`: below zero the car never changes lanes, zero waits for a nudge on the wheel. */
    val laneTimer: Int = 0,
) {
    val engaged get() = pilot == Pilot.Engaged || pilot == Pilot.Overriding
    /** One word for a car seen from outside a ride. */
    val status get() = when {
        !onroad -> "Parked"
        engaged -> pilot.label
        else -> "Driving"
    }
    /** The car only changes lanes while it steers, lane changes are on, and it is fast enough. */
    val changesLanes get() = engaged && laneTimer >= 0 && mph >= LANE_CHANGE_MPH

    companion object { const val LANE_CHANGE_MPH = 20 }
}

enum class Tone { Plain, Active, Warn }

/**
 * What to tell the driver about a lane change. The phone can never start one: the car only moves
 * after the driver signals, so every stage either asks for the signal or mirrors what the car is doing.
 */
sealed interface LanePrompt {
    val side: Side
    val text: String
    val tone: Tone get() = Tone.Active

    /** A plain instruction: the car will not change lanes by itself, so the driver does. */
    data class Keep(override val side: Side) : LanePrompt {
        override val text get() = "Keep ${side.word}"
        override val tone get() = Tone.Plain
    }
    data class Signal(override val side: Side) : LanePrompt { override val text get() = "Signal ${side.word}" }
    data class Nudge(override val side: Side) : LanePrompt { override val text get() = "Nudge wheel" }
    data class Waiting(override val side: Side) : LanePrompt { override val text get() = "Changing soon" }
    data class Blocked(override val side: Side) : LanePrompt {
        override val text get() = "Car in blind spot"
        override val tone get() = Tone.Warn
    }
    data class Changing(override val side: Side) : LanePrompt { override val text get() = "Changing lanes" }
}

/** A request to signal that has gone unanswered this long becomes a plain instruction and stays quiet. */
const val LANE_IGNORE_MS = 12_000L

/**
 * [need] is the side the route wants, or null. A signal the driver gave unasked is mirrored too.
 * [waited] is how long the current request has been showing without the driver signalling.
 */
fun lanePrompt(need: Side?, car: CarLive, waited: Long = 0): LanePrompt? {
    val signal = car.blinker
    if (signal != null && car.changesLanes) return when {
        car.lane == LaneStage.Changing -> LanePrompt.Changing(signal)
        car.blindSpot == signal -> LanePrompt.Blocked(signal)
        car.lane == LaneStage.Waiting && car.laneTimer == 0 -> LanePrompt.Nudge(signal)
        car.lane == LaneStage.Waiting -> LanePrompt.Waiting(signal)
        // Signalled a moment ago; the car has not answered yet.
        need == signal -> if (car.laneTimer == 0) LanePrompt.Nudge(signal) else LanePrompt.Waiting(signal)
        else -> need?.let { LanePrompt.Signal(it) }
    }
    need ?: return null
    return if (car.changesLanes && waited < LANE_IGNORE_MS) LanePrompt.Signal(need) else LanePrompt.Keep(need)
}

/** Where the destination stands on its way to the car. The ride never waits for it. */
enum class Handoff(val label: String) {
    Sending("Sending"), OnCar("On car"), Failed("Not sent"), Phone("Phone only"),
    /** The link to a paired comma dropped; the car keeps driving what it holds. */
    Away("Comma not connected"),
    /** The comma answers in a form this app cannot read, so where the route stands is unknown. */
    Unreadable("Status unreadable")
}

/** Navigation on the device arrived after the release branch was cut; a release car cannot take a destination. */
val VehicleState.navigates get() = ble || branch != "release"

/** How long a destination takes to reach the car, or to give up trying. */
val ConnectionState.sendMs get() = when (this) {
    ConnectionState.Local -> 1_200L
    ConnectionState.Lte -> 3_600L
    ConnectionState.Offline -> 4_000L
}

fun handoff(car: VehicleState, sinceSent: Long) = when {
    !car.navigates -> Handoff.Phone
    sinceSent < car.connection.sendMs -> Handoff.Sending
    car.online -> Handoff.OnCar
    else -> Handoff.Failed
}

/** The demo car. A real device replaces this with its own messages; nothing else needs to change. */
object DemoCar {
    private const val ENGAGE_S = 8
    private const val CORNER_M = 30
    // Distances to the next turn at which the demo driver and car act out one lane change.
    private const val ASK_M = 600
    private const val SIGNAL_M = 520
    private const val BLOCKED_M = 470
    private const val CHANGE_M = 430
    private const val DONE_M = 360
    private const val CRUISE_MPH = 64
    // The distances above are for a car at this speed. A faster car starts sooner, so a lane change takes as long.
    private const val PACED_MPH = 29

    /** The distance to the next turn as the lane change sees it: shorter on a fast road. */
    private val Guidance.approach get() = if (mph > PACED_MPH) nextMeters * PACED_MPH / mph else nextMeters

    private val Guidance.side get() = when (turn) {
        Turn.Left -> Side.Left
        Turn.Right -> Side.Right
        else -> null
    }

    /** The side the route wants the car on before its next turn. */
    fun need(g: Guidance): Side? = if (g.approach in DONE_M + 1..ASK_M) g.side else null

    /** Parked cars are parked; the second demo car is out driving with openpilot engaged and no ride. */
    fun parked(car: VehicleState) = when {
        car.id == Garage.demo[1].id && car.online -> CarLive(true, Pilot.Engaged, CRUISE_MPH, laneTimer = 3)
        else -> CarLive()
    }

    fun riding(car: VehicleState, g: Guidance): CarLive {
        if (g.arrived) return CarLive(true, Pilot.Ready)
        val timer = if (car.params.longitudinal == "openpilot") 3 else 0
        val side = g.side
        val pilot = when {
            g.elapsed < ENGAGE_S -> Pilot.Ready
            side != null && g.nextMeters < CORNER_M -> Pilot.Overriding
            else -> Pilot.Engaged
        }
        val m = g.approach
        val acting = side != null && pilot == Pilot.Engaged && m in DONE_M + 1..SIGNAL_M
        // Every second lane change meets a car in the blind spot first, on cars that can see one.
        val blocked = acting && car.params.blindSpot && g.step % 2 == 1 && m > CHANGE_M && m <= BLOCKED_M
        return CarLive(true, pilot, g.mph, if (acting) side else null, if (blocked) side else null, when {
            !acting -> LaneStage.Off
            m <= CHANGE_M -> LaneStage.Changing
            else -> LaneStage.Waiting
        }, timer)
    }
}
