package app.comma.link

import app.comma.core.*
import kotlinx.serialization.json.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * The app's route documents, read by the car's own parser (`tools/turnpilot/check_doc.py`). The route is the car
 * repository's Plano fixture, as Valhalla returns it. Skipped when the turnpilot repository is not beside this one.
 */
class DocTest {
    private val turnpilot = File(System.getProperty("user.dir"), "../../turnpilot").canonicalFile
    private val python = File(turnpilot, ".venv/bin/python")
    private val script = File(System.getProperty("user.dir"), "../tools/turnpilot/check_doc.py").canonicalFile
    private lateinit var process: Process
    private fun fixture(name: String) = Json.parseToJsonElement(javaClass.getResource("/turnpilot/$name")!!.readText()).jsonObject
    // Valhalla's default shape is polyline6; the car's fixture spells the same line as GeoJSON.
    private val found = Valhalla.parse(fixture("valhalla_plano_polyline6.json"))!!
    private val origin = TurnPilot.Origin(33.019764, -96.706563, 270)
    private val dest = TurnPilot.Destination(33.077948, -96.750111, "Independence Parkway")

    @Before
    fun start() {
        assumeTrue("needs ../turnpilot/.venv", python.canExecute() && script.isFile)
        process = ProcessBuilder(python.path, script.path).directory(turnpilot).start()
    }

    @After
    fun stop() { if (::process.isInitialized) process.destroy() }

    private val reader by lazy { process.inputStream.bufferedReader() }

    private fun car(doc: JsonObject, pose: Pair<Double, Double>? = null): JsonObject {
        val request = buildJsonObject {
            put("doc", doc)
            pose?.let { (lat, lon) -> putJsonObject("pose") { put("lat", lat); put("lon", lon); put("bearing", 270); put("speed", 8) } }
        }
        process.outputStream.write((request.toString() + "\n").toByteArray())
        process.outputStream.flush()
        val line = reader.readLine() ?: error(process.errorStream.bufferedReader().readText())
        return Json.parseToJsonElement(line).jsonObject
    }

    private fun JsonObject.str(key: String) = this[key]?.jsonPrimitive?.contentOrNull

    @Test
    fun theCarTakesAValhallaRoute() {
        val doc = TurnPilot.route("cc-1", 1, 1_765_900_000_000, origin, dest, found.steps)
        // Pruned of the intersections the car never reads, the 12 km route fits the car's limit unwrapped.
        assertTrue(TurnPilot.size(doc) < TurnPilot.GZ_ABOVE)
        val sent = RouteDocs.forCar(doc)
        val read = car(sent)
        assertEquals(read.toString(), "route", read.str("kind"))
        assertEquals("cc-1", read.str("id"))
        assertEquals("osrm", read.str("shape"))
        assertEquals(TurnPilot.PROVIDER, read.str("provider"))
        assertEquals("false", read.str("gz"))
        // The car reads the pruned route as it reads the router's own steps.
        val whole = JsonObject(doc + ("osrm" to buildJsonObject {
            put("steps", JsonArray(found.steps.map { JsonObject(it.jsonObject - "voiceInstructions") }))
        }))
        assertTrue(TurnPilot.size(whole) > TurnPilot.MAX_DOC_BYTES)
        val unpruned = car(RouteDocs.forCar(whole))
        listOf("steps", "turns", "roads", "meters", "points").forEach { assertEquals(it, unpruned[it], read[it]) }
        assertEquals(found.route.steps.size, read["steps"]!!.jsonPrimitive.int)
        assertEquals("Independence Parkway", read["destination"]!!.jsonObject.str("name"))
        // The preview draws the very line the car follows.
        val plan = RoutePlan.of(Place("Independence Parkway", "", lat = dest.lat, lon = dest.lon), found.route)
        assertEquals(read["meters"]!!.jsonPrimitive.double, plan.meters.toDouble(), read["meters"]!!.jsonPrimitive.double * .005)
        assertEquals(listOf(Turn.Right, Turn.Left, Turn.Right, Turn.Left, Turn.Right), found.route.steps.drop(1).dropLast(1).map { it.turn })
    }

    @Test
    fun geoJsonStepsDrawTheSameLine() {
        val geo = Valhalla.parse(fixture("valhalla_plano.json"))!!
        assertEquals(found.route.steps.size, geo.route.steps.size)
        found.route.steps.zip(geo.route.steps).forEach { (a, b) ->
            assertEquals(a.copy(line = ""), b.copy(line = ""))
            val (p, q) = decodeLine(a.line, 6) to decodeLine(b.line, 6)
            assertEquals(p.size, q.size)
            p.zip(q).forEach { (u, v) -> assertTrue(u.distance(v) < .5) }
        }
        val read = car(RouteDocs.forCar(TurnPilot.route("cc-6", 6, 0, origin, dest, geo.steps)))
        assertEquals(read.toString(), "route", read.str("kind"))
    }

    @Test
    fun theCarTakesItWhereTheCarStands() {
        val read = car(RouteDocs.forCar(TurnPilot.route("cc-2", 2, 0, origin, dest, found.steps)), origin.lat to origin.lon)
        assertEquals(read.toString(), "route", read.str("kind"))
        val far = car(RouteDocs.forCar(TurnPilot.route("cc-3", 3, 0, origin, dest, found.steps)), 33.2 to -96.9)
        assertEquals("reject", far.str("kind"))
        assertEquals("farFromCar", far.str("cause"))
    }

    @Test
    fun aRerouteCarriesItsAnswerAndParent() {
        val doc = TurnPilot.route("cc-4", 4, 0, origin, dest, found.steps, answers = 12, parent = "cc-1")
        val read = car(RouteDocs.forCar(doc))
        assertEquals(12, read["answers"]!!.jsonPrimitive.int)
        assertEquals("cc-1", read.str("parent"))
    }

    @Test
    fun cancelAndPlainDocuments() {
        val cancel = car(TurnPilot.cancel("cc-1"))
        assertEquals("cancel", cancel.str("kind"))
        assertEquals("cc-1", cancel.str("id"))
        // A short route goes plain: the first two steps and the arrival, ungzipped.
        val short = JsonArray(found.steps.take(2))
        val plain = RouteDocs.forCar(TurnPilot.route("cc-5", 5, 0, origin, dest, short))
        assertNull(plain["gz"])
        val read = car(plain)
        assertEquals(read.toString(), "route", read.str("kind"))
        assertEquals("false", read.str("gz"))
    }
}
