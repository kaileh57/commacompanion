package app.comma.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * What the car's navigation says about itself: the `TurnPilotNavStatus` param, `status.v1.json`. Words stay
 * strings, so a value a newer car adds reads as unknown rather than failing the whole document.
 */
@Serializable
data class NavStatus(
    val v: Int = 0,
    val proto: Proto = Proto(),
    val caps: List<String> = emptyList(),
    @SerialName("exec_providers") val execProviders: List<String> = emptyList(),
    val boot: String = "",
    val seq: Long = 0,
    @SerialName("ts_ms") val tsMs: Long = 0,
    val onroad: Boolean = false,
    val route: RouteStatus = RouteStatus(),
    val progress: Progress? = null,
    val next: Next? = null,
    val lane: Lane? = null,
    val car: CarState? = null,
    val request: Request? = null,
    val phone: PhoneState? = null,
    val alert: Alert? = null,
    val abandoned: List<String> = emptyList(),
    @SerialName("request_seq") val requestSeq: Long = 0,
    val vehicle: Vehicle? = null,
) {
    /** The car the comma last drove, from its own car parameters. */
    @Serializable
    data class Vehicle(val fingerprint: String = "", val brand: String = "", val name: String = "")

    @Serializable data class Proto(val min: Int = 0, val max: Int = 0)

    @Serializable
    data class RouteStatus(val id: String? = null, val state: String = "idle", val reason: String? = null,
                           val provider: String? = null, val answers: Long? = null, val executable: Boolean = true,
                           /** The route the car drives, also while [id] names a document it just refused. */
                           val running: String? = null,
                           /** A document the car holds until the current turn winds down. */
                           val waiting: String? = null,
                           /** "car" while TurnPilot steers the turns, "driver" while it only shows the route. */
                           val turns: String? = null)

    @Serializable
    data class Progress(val step: Int = 0, val s: Double = 0.0, @SerialName("m_to_next") val toNext: Double = 0.0,
                        @SerialName("m_left") val left: Double = 0.0, @SerialName("s_left") val secondsLeft: Double = 0.0,
                        val gps: String = "ok")

    @Serializable
    data class Next(val step: Int = 0, val turn: String = "Ahead", val kind: String = "none", val side: String = "none",
                    val angle: Double = 0.0, val road: String = "", val phase: String = "pending",
                    @SerialName("v_turn") val vTurn: Double? = null, val manual: Boolean = false,
                    val signal: Signal? = null)

    /** The car's own turn-signal prompt; [state] is wanted, on or late, and [text] is what the car shows and says. */
    @Serializable
    data class Signal(val side: String = "none", val road: String = "", val text: String = "", val state: String = "wanted")

    @Serializable
    data class Lane(val need: String? = null, val why: String? = null, val stage: String = "Off", val by: String? = null)

    @Serializable
    data class CarState(val pilot: String = "Off", val blinker: String? = null, val blindSpot: String? = null,
                        val laneTimer: Int = 0)

    @Serializable
    data class Request(val seq: Long = 0, val kind: String = "reroute", val reason: String? = null,
                       @SerialName("since_ms") val sinceMs: Long = 0, val pose: Pose = Pose(), val avoid: Avoid? = null,
                       /** Where a bare destination wants to go, for a request of kind "route". */
                       val destination: Destination? = null)

    @Serializable
    data class Destination(val lat: Double = 0.0, val lon: Double = 0.0, val name: String = "")

    @Serializable
    data class Pose(val lat: Double = 0.0, val lon: Double = 0.0, val bearing: Double? = null,
                    val speed: Double? = null, val acc: Double? = null)

    @Serializable
    data class Avoid(val step: Int = 0, val lat: Double = 0.0, val lon: Double = 0.0, val kind: String = "none",
                     val side: String = "none")

    @Serializable data class PhoneState(val state: String = "unknown", val link: String? = null)

    @Serializable data class Alert(val event: String = "", val text: String = "")

    /** True when this status was written after [other]: a new navd boot, or a later write in the same one. */
    fun newerThan(other: NavStatus?) = other == null || boot != other.boot || seq > other.seq

    /** Speaks protocol 1, the one this app writes. */
    val speaksV1 get() = v == 1 && proto.min <= 1 && 1 <= proto.max

    /** The route the car holds now, which a new trip names as its parent. */
    val current get() = route.id?.takeIf { route.state !in setOf("idle", "ended", "rejected", "arrived") }

    /** The route the car drives: named outright by newer cars, else [current]. A new document names it as parent. */
    val held get() = route.running ?: current

    /**
     * The id a new document names as `parent`. A car that reports route.turns reports route.running too, null when it
     * drives nothing (a bare destination, a route it only shows): that null is the answer, not route.id.
     */
    val parent get() = if (route.turns != null) route.running else held

    /**
     * True while this status describes route [id] as the car drives it: by name, or, while the car shows its refusal
     * of some other document, through the route it keeps driving.
     */
    fun drives(id: String?) = id != null && when {
        route.running != null -> route.running == id
        route.state == "rejected" -> route.id != id && (progress != null || next != null)
        else -> route.id == id && route.state != "idle"
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true; isLenient = false }
        fun parse(text: String): NavStatus? = runCatching { Json.parseToJsonElement(text) }.getOrNull()?.let(::parse)
        fun parse(element: JsonElement): NavStatus? =
            runCatching { json.decodeFromJsonElement(serializer(), whole(element)) }.getOrNull()

        /** JSON Schema's "integer" takes 1.0 too: such numbers become whole ones before the typed read. */
        private fun whole(e: JsonElement): JsonElement = when (e) {
            is JsonObject -> JsonObject(e.mapValues { whole(it.value) })
            is JsonArray -> JsonArray(e.map(::whole))
            is JsonPrimitive -> e.takeIf { !it.isString }?.content?.takeIf { '.' in it || 'e' in it || 'E' in it }
                ?.toDoubleOrNull()?.takeIf { it % 1.0 == 0.0 && kotlin.math.abs(it) < 9e15 }?.let { JsonPrimitive(it.toLong()) } ?: e
            else -> e
        }
    }
}

/** What became of a route the phone sent, as the car's status reports it. */
sealed interface Receipt {
    /** No newer status names the route yet. */
    data object Waiting : Receipt
    /** The car holds the route: driving it, or keeping it for the next drive. */
    data class Taken(val state: String) : Receipt
    /** The car refused it, for [cause] (a CONTRACT rejection cause). */
    data class Refused(val cause: String) : Receipt
    /** The car holds it until the current turn winds down. */
    data object Deferred : Receipt

    companion object {
        const val CONFIRM_MS = 5_000L

        /** Reads [now] against the status [before] the send. */
        fun of(id: String, before: NavStatus?, now: NavStatus?): Receipt {
            if (now == null || !now.newerThan(before)) return Waiting
            if (now.route.waiting == id) return Deferred
            if (now.route.running == id && now.route.id != id) return Taken("active")
            if (now.route.id != id) return Waiting
            return when (now.route.state) {
                "rejected" -> Refused(now.route.reason ?: "unknown")
                "held" -> if (now.route.executable) Taken("held") else Refused(now.route.reason ?: "provider")
                "ended" -> Refused(now.route.reason ?: "ended")
                "idle" -> Waiting
                else -> Taken(now.route.state)
            }
        }
    }
}

/**
 * The car's open request for a route, answered once per (seq, since_ms) as the contract asks. [pose] is null when the
 * car had no fix as the request opened, as under an overpass: the answer then starts from a fresher position.
 */
data class RouteAsk(val seq: Long, val sinceMs: Long, val kind: String, val pose: NavStatus.Pose?, val avoid: NavStatus.Avoid?,
                    val destination: NavStatus.Destination? = null) {
    val key get() = seq to sinceMs

    companion object {
        fun of(status: NavStatus?): RouteAsk? {
            val r = status?.request ?: return null
            if (r.seq <= 0) return null
            return RouteAsk(r.seq, r.sinceMs, r.kind, r.pose.takeIf { it.lat != 0.0 || it.lon != 0.0 }, r.avoid,
                r.destination?.takeIf { it.lat != 0.0 || it.lon != 0.0 })
        }
    }
}
