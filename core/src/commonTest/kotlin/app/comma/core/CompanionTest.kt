package app.comma.core

import kotlin.test.*

class CompanionTest {
    private val now = 1_800_000_000_000L
    private val seed = CompanionState(drives = seedDrives(now))

    @Test fun fingerprintPrunesUnsupportedHardware() {
        val signals = seed.current.params.signals()
        assertTrue(signals.any { it.name == "Tiny Chestnut" })
        assertTrue(signals.any { it.value == "Smart DSU" })
        assertFalse(signals.any { it.name in listOf("Blind spot", "Road signs") })
        assertEquals("0 mph · Torque", signals.first().value)
        assertTrue(seed.fleet[1].params.signals().any { it.value == "CAN BSM" })
        assertTrue(seed.fleet[1].params.signals().none { it.name == "Tiny Chestnut" })
        assertEquals(Body.entries.toSet(), (Garage.demo + Garage.discoveries).map { it.body }.toSet())
    }

    @Test fun selectedVehicleOwnsItsData() {
        val first = seed.history.first()
        val changed = seed.updateDrive(first.id) { it.copy(preserve = true) }
            .vehicle { it.copy(sshUser = "alex") }.select(seed.fleet[1].id)
        assertTrue(changed.history.none { it.vehicleId == first.vehicleId })
        assertTrue(changed.current.sshUser.isEmpty())
        assertEquals(changed, changed.updateDrive(first.id) { it.copy(preserve = false) })
        assertTrue(changed.select(first.vehicleId).history.first().preserve)
        assertEquals(changed, changed.select("unknown"))
    }

    @Test fun drivingBlocksOffroadChanges() {
        val s = seed.start(destinations.first(), now)
        assertTrue(s.driving)
        assertEquals(s, s.vehicle { it.copy(model = "Other") })
        assertEquals(s, s.select(seed.fleet[1].id))
        assertEquals(s, s.pair(Garage.discoveries.first()))
        assertEquals(s, s.start(destinations.last(), now + 123))
        assertEquals(s, s.updateDrive(s.history.first().id) { it.copy(preserve = true) })
        assertEquals(s, s.toggleFavorite(destinations.last()))
    }

    @Test fun finishIsIdempotentAndClamped() {
        val s = seed.copy(pace = 1).start(destinations[2], now)
        val result = s.finish(now + 14_000)
        assertEquals(182, result.history.first().meters)
        assertEquals(14, result.history.first().durationSec)
        assertEquals(destinations[2], result.recent.single())
        assertEquals(result, result.finish(now + 90_000))
        assertEquals(s.active!!.plan.meters, s.finish(now + 10_000_000).history.first().meters)
        assertEquals(0, s.finish(now - 200L).history.first().meters)
    }

    @Test fun aFasterDemoDriveCoversTheSameRoadSooner() {
        val slow = seed.copy(pace = 1).start(destinations[2], now).active!!
        val fast = seed.copy(pace = 4).start(destinations[2], now).active!!
        assertEquals(slow.frame(now + 12_000).traveled, fast.frame(now + 3_000).traveled)
        assertEquals(slow.plan.durationMs, fast.plan.durationMs, "the route and its figures do not change")
        assertTrue(fast.frame(now + slow.plan.durationMs / 4 + 1).arrived)
        // A pace nobody offers is not kept, and the pace of a drive under way does not change with the setting.
        assertEquals(PACES.last(), seed.copy(pace = 99).start(destinations[2], now).active!!.pace)
        assertEquals(4, seed.copy(pace = 4).start(destinations[2], now).copy(pace = 1).active!!.pace)
    }

    @Test fun allRoutesAdvanceAndArrive() {
        destinations.forEach { place ->
            val plan = RoutePlan.forPlace(place)
            val start = plan.at(0)
            var prior = start
            for (millis in 0L..plan.durationMs step 100L) {
                val g = plan.at(millis)
                assertTrue(g.remaining <= prior.remaining)
                assertTrue(g.nextMeters <= g.remaining)
                assertTrue(g.position.distance(prior.position) < 2)
                assertTrue(g.leg >= prior.leg)
                assertTrue(g.traveled + g.remaining in plan.meters..plan.meters + 1)
                prior = g
            }
            val end = plan.at(plan.durationMs)
            assertEquals(Turn.Arrive, end.turn)
            assertEquals(0, end.remaining)
            assertEquals(plan.points.last(), end.position)
            assertEquals(place.name, end.road)
            assertEquals(end, plan.at(Long.MAX_VALUE))
        }
    }

    @Test fun savedStateRoundTripsWithActiveTrip() {
        val d = seed.history.first()
        val s = seed.copy(theme = Theme.Blueprint, reducedMotion = true, voice = false, metric = true)
            .updateDrive(d.id) { it.copy(preserve = true, bookmarks = listOf(1, 3000), positionMs = 3210) }
            .pair(Garage.discoveries.last()).start(Place("Union Square", "Custom", 3), now)
        val restored = CompanionCodec.decode(CompanionCodec.encode(s))
        assertEquals(s, restored)
        assertEquals(s.active?.frame(now + 3000), restored.active?.frame(now + 3000))
        assertEquals(restored, restored.pair(Garage.discoveries.last()))
    }

    @Test fun corruptGarageRejectedAndUnknownFieldsIgnored() {
        assertFailsWith<IllegalArgumentException> { CompanionCodec.decode("""{"fleet":[]}""") }
        assertFailsWith<IllegalArgumentException> { CompanionCodec.decode("""{"selected":"missing"}""") }
        assertEquals(CompanionState(), CompanionCodec.decode("""{"future":"new"}"""))
    }

    @Test fun uploadedTimeExcludesMeteredAndOfflineIntervals() {
        val a = Upload(enabled = true).sync(now, ConnectionState.Local)
        val b = a.sync(now + 17_000, ConnectionState.Lte)
        assertNull(b.started)
        assertEquals("Wi-Fi wait", b.status(now + 100_000))
        val c = b.copy(wifiOnly = false).sync(now + 100_000, ConnectionState.Lte)
        val d = c.sync(now + 110_000, ConnectionState.Offline)
        assertEquals(27_000L, d.elapsed(now + 300_000))
        val e = d.sync(now + 500_000, ConnectionState.Local).sync(now + 600_000, ConnectionState.Local)
        assertEquals(1f, e.fraction(now + 600_000))
        assertFalse(e.enabled)
        assertNull(e.started)
    }

    @Test fun deviceOperationsRecoverAfterDeath() {
        val name = "Fairy Tale v1.1"
        val pending = seed.vehicle { it.startJob(JobType.Model, now, name) }
        assertEquals(pending, pending.start(destinations.first(), now + 1))
        assertEquals(seed.current.model, pending.settle(now + 3100).current.model)
        val recovered = CompanionCodec.decode(CompanionCodec.encode(pending)).settle(now + 3500)
        assertEquals(name, recovered.current.model)
        assertNull(recovered.current.job)
        assertEquals(recovered, recovered.settle(now + 8500))
        val other = seed.fleet[1]
        assertEquals(other, other.startJob(JobType.Model, now, name))
        val offline = seed.fleet.last()
        assertEquals(offline, offline.startJob(JobType.Update, now))
    }

    @Test fun motionReversesWithoutDiscontinuities() {
        val samples = (0..1000).map { NavDropInTransitionState(it / 1000f) }
        assertEquals(1f, samples.first().scale)
        assertEquals(.18f, samples.last().scale, .0001f)
        assertEquals(0f, samples.first().puck)
        assertEquals(1f, samples.last().puck)
        assertTrue(samples.zipWithNext().all { (x, y) -> x.scale >= y.scale && x.pitch <= y.pitch })
    }

    @Test fun allEventsOnTimelineAreReachable() {
        val drive = seed.history.first()
        assertEquals(Engagement.entries.toSet(), (0L..Timeline.CLIP_MS step 50).map { Timeline.sample(it).state }.toSet())
        assertTrue(Timeline.markers(drive).containsAll(drive.bookmarks))
        assertEquals(drive.bookmarks.size + 2, Timeline.markers(drive).size)
    }
}
