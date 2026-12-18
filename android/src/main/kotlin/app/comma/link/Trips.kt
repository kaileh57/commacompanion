package app.comma.link

import app.comma.CompanionApp
import app.comma.core.*
import app.comma.navigation.Osm
import kotlinx.serialization.json.*
import java.io.File

/** A trip's route documents: built from the route on the phone, answered to the car's requests, and logged. */
internal object Trips {
    /** The document for the route the trip holds. [parent] names the route a new trip replaces on the car. */
    fun document(trip: Trip, seq: Int, parent: String? = null): JsonObject {
        val route = trip.route ?: throw IllegalStateException("no route")
        val steps = Json.parseToJsonElement(route.osrm ?: throw IllegalStateException("not an OSM route")).jsonArray
        val line = route.steps.flatMap { decodeLine(it.line, it.precision) }
        val dest = TurnPilot.Destination(trip.destination.lat ?: line.last().lat, trip.destination.lon ?: line.last().lon,
            trip.destination.name)
        return TurnPilot.route(trip.carRoute!!, seq, trip.started, TurnPilot.Origin(line.first().lat, line.first().lon),
            dest, steps, parent = parent)
    }

    /** A reroute answer: the document, the route the trip follows once the car drives it, and the request it answers. */
    class Answer(val id: String, val doc: JsonObject, val route: Route, val key: Pair<Long, Long>)

    /**
     * The answer to the car's open request: a fresh Valhalla route that avoids the turn the car could not take, from
     * [fresh] (the car's own position now) or else the pose it asked from. Null when no route could be found, or
     * when there is no position to route from. The trip keeps its route until the car drives the answer.
     */
    suspend fun answer(trip: Trip, status: NavStatus?, fresh: CarPose?, seq: () -> Int): Answer? {
        val ask = RouteAsk.of(status) ?: return null
        val from = fresh?.let { TurnPilot.Origin(it.lat, it.lon, TurnPilot.heading(it.bearing, it.speed)) }
            ?: ask.pose?.let { TurnPilot.Origin(it.lat, it.lon, TurnPilot.heading(it.bearing, it.speed)) } ?: return null
        val avoid = ask.avoid?.takeIf { it.lat != 0.0 || it.lon != 0.0 }?.let { listOf(it.lat to it.lon) }.orEmpty()
        val found = Osm.route(trip.destination, from, avoid, fresh = true) ?: return null
        val now = System.currentTimeMillis()
        val id = TurnPilot.newId(now)
        val end = found.route.steps.last().let { decodeLine(it.line, it.precision).last() }
        val dest = trip.destination.let { TurnPilot.Destination(it.lat ?: end.lat, it.lon ?: end.lon, it.name) }
        val doc = TurnPilot.route(id, seq(), now, from, dest, found.steps, answers = ask.seq,
            parent = status?.held ?: trip.carRoute)
        return Answer(id, doc, found.route, ask.key)
    }

    /**
     * Every document the phone writes to the car, one JSON line each, under the app's external files. A debug build
     * can be read with `adb pull /sdcard/Android/data/app.comma.companion/files/turnpilot`.
     */
    fun log(app: CompanionApp, trip: String, kind: String, doc: JsonObject) = runCatching {
        val dir = File(app.getExternalFilesDir(null), "turnpilot").apply { mkdirs() }
        val line = buildJsonObject {
            put("t", System.currentTimeMillis())
            put("kind", kind)
            put("bytes", TurnPilot.size(doc))
            put("doc", doc)
        }
        File(dir, "trip-$trip.jsonl").appendText(TurnPilot.compact(line) + "\n")
    }
}
