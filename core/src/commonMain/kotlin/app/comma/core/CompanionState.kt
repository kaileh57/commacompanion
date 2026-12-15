package app.comma.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The speeds a demo drive can run at; the car itself is not there to set the pace. */
val PACES = listOf(1, 2, 4, 8)
const val FAST_PACE = 4

/** Persisted state. Every mutation is a pure transformation, including time-based transitions. */
@Serializable
data class CompanionState(
    val createdAt: Long = 0L,
    val fleet: List<VehicleState> = Garage.demo,
    val selected: String = Garage.demo.first().id,
    val theme: Theme = Theme.Obsidian,
    val voice: Boolean = true,
    val haptics: Boolean = true,
    val metric: Boolean = false,
    val reducedMotion: Boolean = false,
    /** How many times faster than the clock a demo drive runs. */
    val pace: Int = FAST_PACE,
    val recent: List<Place> = emptyList(),
    val favorites: List<Place> = listOf(destinations[0], destinations[1]),
    val drives: List<Drive> = emptyList(),
    val active: Trip? = null,
) {
    val current get() = fleet.first { it.id == selected }
    val driving get() = active != null
    val history get() = drives.filter { it.vehicleId == selected }
    /** The selected car's lifetime figures, as the device reports them. */
    val totals get() = history.let { h -> Totals(h.sumOf { it.meters.toLong() }, h.size, h.sumOf { it.durationSec.toLong() }) }

    fun select(id: String) =
        if (driving || fleet.none { it.id == id }) this else copy(selected = id)

    fun pair(device: VehicleState): CompanionState =
        if (driving || fleet.any { it.id == device.id }) this
        else copy(fleet = fleet + device, selected = device.id)

    fun vehicle(change: (VehicleState) -> VehicleState): CompanionState = if (driving) this
        else copy(fleet = fleet.map { if (it.id == selected) change(it) else it })

    fun updateDrive(id: String, change: (Drive) -> Drive): CompanionState =
        if (driving) this else copy(drives = drives.map {
            if (it.id == id && it.vehicleId == selected) change(it) else it
        })

    fun toggleFavorite(place: Place) = if (driving) this else copy(
        favorites = if (place in favorites) favorites - place else (favorites + place).takeLast(20)
    )

    fun start(place: Place, now: Long, route: Route? = null): CompanionState {
        if (driving || current.job != null) return this
        return copy(active = Trip(selected, place, now, route, pace.coerceIn(PACES.first(), PACES.last())), recent = (listOf(place) + recent).distinct().take(8))
    }

    fun finish(now: Long): CompanionState {
        val trip = active ?: return this
        val frame = trip.frame(now)
        val drive = Drive("${trip.vehicleId}-${trip.started}", trip.vehicleId, trip.destination.name,
            trip.started, frame.traveled, frame.elapsed.coerceAtLeast(1), 88, origin = trip.plan.at(0).street, route = trip.route)
        return copy(active = null, drives = listOf(drive) + drives)
    }

    fun settle(now: Long) = copy(fleet = fleet.map { it.settle(now) })

    fun needsSettlement(now: Long) = fleet.any {
        it.job?.progress(now) == 1f || (it.upload.enabled && it.upload.fraction(now) == 1f) || it.files.due(now)
    }
}

object CompanionCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(state: CompanionState): String = json.encodeToString(state)
    fun decode(text: String): CompanionState = json.decodeFromString<CompanionState>(text).also {
        require(it.fleet.isNotEmpty() && it.fleet.map { v -> v.id }.distinct().size == it.fleet.size)
        require(it.fleet.any { v -> v.id == it.selected })
        require(it.active == null || it.active.vehicleId == it.selected)
        require(it.fleet.all { v -> v.job == null || v.job.duration > 0 })
    }
}
