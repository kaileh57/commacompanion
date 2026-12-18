package app.comma.link

import app.comma.core.*
import app.comma.navigation.Osm
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * One real Photon search and one real Valhalla route, at the car repository's public Plano fixture points, read by
 * the car's own parser. It sends two requests to public services, so it runs only with `OSM_LIVE=1`.
 */
class LiveOsmTest {
    private val turnpilot = File(System.getProperty("user.dir"), "../../turnpilot").canonicalFile
    private val python = File(turnpilot, ".venv/bin/python")
    private val script = File(System.getProperty("user.dir"), "../tools/turnpilot/check_doc.py").canonicalFile
    private var process: Process? = null

    @After
    fun stop() { process?.destroy() }

    @Test
    fun aLiveRouteReachesTheCar() = runBlocking {
        assumeTrue("set OSM_LIVE=1", System.getenv("OSM_LIVE") == "1")
        assumeTrue("needs ../turnpilot/.venv", python.canExecute() && script.isFile)
        val near = Point.at(33.019764, -96.706563)
        val places = Osm.suggest("Independence Parkway, Plano", near)
        assertTrue("Photon found nothing", places.isNotEmpty())
        val place = places.first()
        println("PHOTON ${places.size} first=${place.name} | ${place.detail} @ ${place.lat},${place.lon} id=${place.id}")
        assertEquals(33.0, place.lat!!, 1.0)
        assertEquals(-96.7, place.lon!!, 1.0)

        val origin = TurnPilot.Origin(33.019764, -96.706563, 270)
        val found = Osm.route(place, origin)
        assertNotNull("Valhalla gave no route", found)
        found!!
        println("VALHALLA steps=${found.route.steps.size} meters=${found.meters} seconds=${found.route.seconds} " +
            "turns=${found.route.steps.map { it.turn }} roads=${found.route.steps.map { it.road }.take(4)}")

        val doc = TurnPilot.route("cc-live", 1, System.currentTimeMillis(), origin,
            TurnPilot.Destination(place.lat!!, place.lon!!, place.name), found.steps)
        val sent = RouteDocs.forCar(doc)
        println("DOC bytes=${TurnPilot.size(doc)} sent=${TurnPilot.size(sent)}")
        val p = ProcessBuilder(python.path, script.path).directory(turnpilot).start().also { process = it }
        val request = buildJsonObject {
            put("doc", sent)
            putJsonObject("pose") { put("lat", origin.lat); put("lon", origin.lon); put("bearing", 270); put("speed", 8) }
        }
        p.outputStream.write((request.toString() + "\n").toByteArray())
        p.outputStream.flush()
        val read = Json.parseToJsonElement(p.inputStream.bufferedReader().readLine()
            ?: error(p.errorStream.bufferedReader().readText())).jsonObject
        println("CAR $read")
        assertEquals(read.toString(), "route", read["kind"]?.jsonPrimitive?.content)
        assertEquals(found.route.steps.size, read["steps"]!!.jsonPrimitive.int)
        val plan = RoutePlan.of(place, found.route)
        val meters = read["meters"]!!.jsonPrimitive.double
        assertEquals(meters, plan.meters.toDouble(), meters * .005)
    }
}
