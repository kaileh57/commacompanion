package app.comma.core

import kotlinx.serialization.json.*
import kotlin.test.*

class NavStatusTest {
    // The contract's own example, with a real pose in the request.
    private val example = """
        {"v":1,"proto":{"min":0,"max":1},"caps":["v0","gz","osrm","cancel","bare_destination","lanes","keep"],
         "exec_providers":["valhalla_osrm","fixture_osm","sim"],
         "boot":"navd-start-id","seq":431,"ts_ms":0,"last_active_mono":0,"onroad":true,
         "route":{"id":"6f1c","state":"rerouting","reason":"skippedTurn","provider":"valhalla_osrm","answers":12,
                  "received_mono":0,"executable":true},
         "progress":{"step":4,"s":2140.5,"m_to_next":212,"m_left":8120,"s_left":610,"gps":"ok"},
         "next":{"step":5,"turn":"Left","kind":"turn","side":"left","angle":-88,"road":"Elm St",
                 "phase":"armed","v_turn":2.7,"manual":false},
         "lane":{"need":"left","why":"lanes","stage":"Waiting","by":"nav"},
         "car":{"pilot":"Engaged","blinker":null,"blindSpot":null,"laneTimer":0},
         "request":{"seq":12,"kind":"reroute","reason":"skippedTurn","since_ms":0,
                    "pose":{"lat":33.0198,"lon":-96.7066,"bearing":92,"speed":11.2,"acc":3.1},
                    "avoid":{"step":5,"lat":33.02,"lon":-96.70,"kind":"turn","side":"left"}},
         "phone":{"state":"ok","link":"ble"},
         "alert":{"event":"tpNavSkip","text":"Turn skipped: too fast"},
         "abandoned":["0b9e"],"request_seq":12,"some_future_field":{"x":1}}
    """.trimIndent()

    private val idle = """{"v":1,"proto":{"min":0,"max":1},"caps":[],"exec_providers":["valhalla_osrm"],
        "boot":"b","seq":3,"ts_ms":0,"onroad":false,"route":{"id":null,"state":"idle"}}"""

    @Test
    fun readsTheContractExample() {
        val s = assertNotNull(NavStatus.parse(example))
        assertTrue(s.speaksV1)
        assertEquals("rerouting", s.route.state)
        assertEquals(212.0, s.progress?.toNext)
        assertEquals("Left", s.next?.turn)
        assertEquals("armed", s.next?.phase)
        assertEquals("Waiting", s.lane?.stage)
        assertEquals("Engaged", s.car?.pilot)
        assertNull(s.car?.blinker)
        assertEquals("Turn skipped: too fast", s.alert?.text)
        assertEquals("6f1c", s.current)
        val ask = assertNotNull(RouteAsk.of(s))
        assertEquals(12L to 0L, ask.key)
        assertEquals("left", ask.avoid?.side)
    }

    @Test
    fun readsTheSmallestStatus() {
        val s = assertNotNull(NavStatus.parse(idle))
        assertNull(s.current)
        assertNull(RouteAsk.of(s))
        assertNull(s.progress)
    }

    @Test
    fun aRouteIsTakenOnlyByANewerStatusNamingIt() {
        val before = NavStatus.parse(idle)
        fun after(state: String, seq: Long = 4, id: String = "r1", reason: String? = null, executable: Boolean = true) =
            before!!.copy(seq = seq, route = NavStatus.RouteStatus(id, state, reason, executable = executable))
        assertEquals(Receipt.Waiting, Receipt.of("r1", before, before))
        assertEquals(Receipt.Waiting, Receipt.of("r1", before, after("pending", seq = 3)))
        assertEquals(Receipt.Waiting, Receipt.of("r1", before, after("pending", id = "r0")))
        assertEquals(Receipt.Taken("pending"), Receipt.of("r1", before, after("pending")))
        assertEquals(Receipt.Taken("active"), Receipt.of("r1", before, after("active")))
        assertEquals(Receipt.Refused("farFromCar"), Receipt.of("r1", before, after("rejected", reason = "farFromCar")))
        assertEquals(Receipt.Refused("provider"), Receipt.of("r1", before, after("held", reason = "provider", executable = false)))
        // A restarted navd counts from zero again under a new boot.
        assertEquals(Receipt.Taken("active"), Receipt.of("r1", before, after("active", seq = 1).copy(boot = "c")))
    }

    @Test
    fun buildsTheContractsDocuments() {
        val origin = TurnPilot.Origin(33.0197, -96.7065, 270)
        val dest = TurnPilot.Destination(33.0779, -96.7501, "Independence Parkway")
        val step = buildJsonObject { put("geometry", "abc"); putJsonArray("voiceInstructions") { add("x") } }
        val doc = TurnPilot.route("r2", 3, 1_765_900_000_000, origin, dest, JsonArray(listOf(step)), answers = 12, parent = "r1")
        assertEquals("valhalla_osrm", doc["provider"]?.jsonPrimitive?.content)
        assertEquals(6, doc["precision"]?.jsonPrimitive?.int)
        assertEquals(12L, doc["answers"]?.jsonPrimitive?.long)
        val sent = doc["osrm"]!!.jsonObject["steps"]!!.jsonArray.single().jsonObject
        assertFalse("voiceInstructions" in sent)
        assertFalse(TurnPilot.compact(doc).contains(", \"") || TurnPilot.compact(doc).contains(": "))
        assertEquals("r1", TurnPilot.withParent(TurnPilot.route("r3", 4, 0, origin, dest, JsonArray(emptyList())), "r1")["parent"]?.jsonPrimitive?.content)
        assertEquals("""{"v":1,"cancel":true,"id":"r2"}""", TurnPilot.compact(TurnPilot.cancel("r2")))
        assertNull(TurnPilot.heading(270.0, 1.0))
        // Below 3 m/s the car ignores its own bearing, so the router gets none.
        assertNull(TurnPilot.heading(270.0, 2.9))
        assertEquals(270, TurnPilot.heading(270.0, 3.0))
        val named = NavStatus.parse("""{"v":1,"vehicle":{"fingerprint":"TOYOTA_PRIUS","brand":"toyota","name":"Toyota Prius"}}""")
        assertEquals("TOYOTA_PRIUS", named?.vehicle?.fingerprint)
        assertEquals(Body.Prius, bodyFor(named!!.vehicle!!.fingerprint))
        assertEquals(359, TurnPilot.heading(-1.2, 5.0))
        assertEquals(0, TurnPilot.heading(359.8, 5.0))
    }

    @Test
    fun asksValhallaAsTheCarsToolDoes() {
        val body = Valhalla.request(TurnPilot.Origin(1.0, 2.0, 90), TurnPilot.Destination(3.0, 4.0, "x"), listOf(5.0 to 6.0))
        val from = body["locations"]!!.jsonArray[0].jsonObject
        assertEquals(90, from["heading"]?.jsonPrimitive?.int)
        assertEquals(45, from["heading_tolerance"]?.jsonPrimitive?.int)
        assertEquals("break", body["locations"]!!.jsonArray[1].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("osrm", body["format"]?.jsonPrimitive?.content)
        assertEquals(5.0, body["exclude_locations"]!!.jsonArray[0].jsonObject["lat"]?.jsonPrimitive?.double)
        assertFalse("heading" in Valhalla.request(TurnPilot.Origin(1.0, 2.0), TurnPilot.Destination(3.0, 4.0, "x"))["locations"]!!.jsonArray[0].jsonObject)
    }
}
