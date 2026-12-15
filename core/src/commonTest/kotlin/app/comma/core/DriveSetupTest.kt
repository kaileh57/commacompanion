package app.comma.core

import kotlin.test.*

class DriveSetupTest {
    private val now = 1_800_000_000_000L
    private val seed = CompanionState(drives = seedDrives(now))

    @Test fun blankQueryListsRecentThenFavoritesThenNearby() {
        val s = seed.copy(recent = listOf(destinations[4]))
        val list = s.suggestions()
        assertEquals(Suggestion(destinations[4], Source.Recent), list.first())
        assertEquals(listOf(Source.Favorite, Source.Favorite), list.drop(1).take(2).map { it.source })
        assertEquals(list.size, list.map { it.place }.distinct().size)
        assertEquals(8, list.size)
        assertTrue(list.none { it.source == Source.Custom })
        assertEquals(3, s.suggestions(limit = 3).size)
    }

    @Test fun typedQueryRanksNamesBeforeDetails() {
        assertEquals("Twin Peaks", seed.suggestions("twin").first().place.name)
        assertEquals("Golden Gate Park", seed.suggestions("park").first().place.name)
        assertEquals("Golden Gate Park", seed.suggestions("gate  park").first().place.name)
        // "Street" only appears in details, so those rows follow any name match.
        val streets = seed.suggestions("street").dropLast(1)
        assertEquals(setOf("Mission Dolores", "Oracle Park"), streets.map { it.place.name }.toSet())
        assertTrue(seed.suggestions("mission park").dropLast(1).isEmpty())
    }

    @Test fun unmatchedTextBecomesOneStableCustomPlace() {
        val list = seed.suggestions("  Union   Square ")
        assertEquals(Source.Custom, list.single().source)
        assertEquals("Union Square", list.single().place.name)
        assertEquals(customPlace("union square").variant, list.single().place.variant)
        assertEquals(Source.Custom, seed.suggestions("Twin").last().source)
        assertTrue(seed.suggestions("ferry building").none { it.source == Source.Custom })
        assertEquals(DriveSetup.MAX_QUERY, customPlace("x".repeat(500)).name.length)
        assertTrue(seed.suggestions("Coit", limit = 1).single().place == destinations[6])
    }

    @Test fun pickerPreviewsTheBestMatchAndStartsIt() {
        val open = DriveSetup()
        assertEquals(destinations[0], open.target(seed))
        assertEquals(destinations[3], open.target(seed.copy(recent = listOf(destinations[3]))))
        val typed = open.type("ocean")
        assertNull(typed.choice)
        assertEquals("Ocean Beach", typed.target(seed).name)
        assertEquals(RoutePlan.forPlace(destinations[2]).meters, typed.plan(seed).meters)
        val chosen = typed.choose(destinations[5])
        assertEquals("Presidio", chosen.query)
        assertEquals(destinations[5], chosen.type("pres").choose(destinations[5]).target(seed))
        assertNull(chosen.type("presi").choice)
        val started = seed.start(chosen, now)
        assertEquals(destinations[5], started.active?.destination)
        assertFalse(chosen.ready(started))
        assertFalse(chosen.ready(seed.vehicle { it.startJob(JobType.Reboot, now) }))
        assertTrue(chosen.ready(seed))
        // Typed text alone is not a destination.
        assertFalse(DriveSetup().type("ocean").ready(seed))
        assertTrue(DriveSetup().free(seed))
        assertTrue(RoutePlan.idle(Point(40.0, -12.0)).idle && !chosen.plan(seed).idle)
        assertEquals(DriveSetup.MAX_QUERY, open.type("y".repeat(300)).query.length)
    }

    @Test fun boundsContainEveryRoute() {
        (destinations + customPlace("Somewhere new")).forEach { place ->
            val plan = RoutePlan.forPlace(place)
            val b = plan.bounds
            assertTrue(plan.points.all { it.x in b.west..b.east && it.y in b.south..b.north })
            assertTrue(b.width > 0 && b.height > 0)
            assertEquals(now + plan.durationMs, plan.arrival(now))
            for (t in 0..plan.durationMs step 1000) {
                val p = plan.at(t).position
                assertTrue(p.x in b.west..b.east && p.y in b.south..b.north)
            }
        }
    }

    @Test fun sharedLinksNameAPlaceOffline() {
        assertNull(sharedPlace(null))
        assertNull(sharedPlace("   "))
        assertEquals("Twin Peaks", sharedPlace("https://maps.google.com/maps?q=Twin+Peaks")?.name)
        assertEquals("Union Square", sharedPlace("Union Square\nhttps://maps.app.goo.gl/demo")?.name)
        assertEquals("Ferry Building", sharedPlace("https://maps.apple.com/?q=Ferry%20Building")?.name)
        assertEquals("Golden Gate Park",
            sharedPlace("https://www.google.com/maps/place/Golden+Gate+Park/@37.123")?.name)
        assertEquals("Ocean Beach", sharedPlace("geo:0,0?q=Ocean%20Beach")?.name)
        assertEquals(destinations[6], sharedPlace("google.navigation:q=Coit+Tower&mode=d"))
        assertEquals("Presidio", sharedPlace("https://www.google.com/maps/dir/?api=1&destination=Presidio")?.name)
        assertEquals("37.77,-122.41", sharedPlace("geo:37.77,-122.41")?.name)
        assertEquals("Café Réveille", sharedPlace("https://maps.apple.com/?q=Caf%C3%A9%20R%C3%A9veille")?.name)
        assertEquals("Dinner", sharedPlace("https://maps.app.goo.gl/x", "Dinner")?.name)
        assertEquals("Shared location", sharedPlace("https://maps.app.goo.gl/x")?.name)
        assertEquals("Shared location", sharedPlace("https://maps.app.goo.gl/x")?.detail)
        assertEquals("Mission Dolores", sharedPlace("Meet at mission dolores at 6")?.name)
        assertEquals("100% real %zz", sharedPlace("https://maps.apple.com/?q=100%25+real+%zz")?.name)
        assertEquals(DriveSetup.MAX_QUERY, sharedPlace("a".repeat(5000))?.name?.length)
    }
}
