package app.comma.core

import kotlin.test.*

class RecordingTest {
    private val now = 1_700_000_000_000
    private val seed = CompanionState(drives = seedDrives(now))
    private val drive = seed.history.first { !it.preserve }
    private fun CompanionState.at(file: RecordingFile, time: Long, segment: Int = 0) =
        current.fileState(history.first { it.id == drive.id }, segment, file, time)

    @Test fun eventsCoverTheDriveInOrderAndNameThePlayhead() {
        seed.history.forEach { d ->
            assertTrue(d.events.all { it.start >= 0f && it.end <= 1f + 1e-4f && it.end > it.start })
            assertEquals(EventKind.Engaged, d.stateAt(0f))
            // openpilot holds the car for the share the summary claims.
            val engaged = d.events.filter { it.kind == EventKind.Engaged }
            assertEquals(d.engagement / 100f, engaged.sumOf { (it.end - it.start).toDouble() }.toFloat(), .01f)
            // Every stretch of hand driving opens with the reason, and then the driver has the car.
            engaged.dropLast(1).forEach { run ->
                assertNotEquals(EventKind.Engaged, d.stateAt(run.end + 1e-4f))
                assertNotNull(d.stateAt(run.end + 1e-4f))
            }
            assertTrue((1..999).any { d.stateAt(it / 1000f) == null })
            assertSame(d.events, d.events)
        }
        // A hard drive has a critical alert, a calm one does not, and no two drives look alike.
        seed.history.forEach { d ->
            assertEquals(d.engagement < 85, d.events.any { it.kind == EventKind.Critical }, d.id)
        }
        assertTrue(seed.history.any { d -> d.events.any { it.kind == EventKind.Prompt } })
        assertEquals(seed.history.size, seed.history.map { d -> d.events.filter { it.kind == EventKind.Engaged } }.toSet().size)
        assertEquals(1, seed.history.first().events.count { it.kind == EventKind.Bookmark })
    }

    @Test fun thePathRunsFromStartToEnd() {
        assertEquals(drive.path.first(), drive.pointAt(0f))
        assertEquals(drive.path.last(), drive.pointAt(1f))
        assertTrue(drive.pointAt(.5f) != drive.path.first() && !drive.pathIsReal)
        assertEquals(drive.segments - 1, drive.segmentAt(1f))
        assertEquals(0, drive.segmentAt(0f))
        assertTrue(drive.segments >= drive.durationSec / 60)
    }

    @Test fun filesUploadOneAtATimeAndStayUploaded() {
        assertEquals(FileState.OnDevice, seed.at(RecordingFile.Road, now))
        val asked = seed.requestFiles(drive, 0..0, listOf(RecordingFile.Road, RecordingFile.Log), now)
        assertEquals(FileState.Uploading(0), asked.at(RecordingFile.Road, now))
        assertEquals(FileState.Uploading(50), asked.at(RecordingFile.Road, now + Files.FILE_MS / 2))
        assertEquals(FileState.Pending, asked.at(RecordingFile.Log, now + Files.FILE_MS / 2))
        // The second file starts when the first ends, settled or not.
        assertEquals(FileState.Ready, asked.at(RecordingFile.Road, now + Files.FILE_MS))
        assertEquals(FileState.Uploading(25), asked.at(RecordingFile.Log, now + Files.FILE_MS * 5 / 4))
        assertTrue(asked.needsSettlement(now + Files.FILE_MS))
        val later = asked.settle(now + Files.FILE_MS * 2)
        assertEquals(FileState.Ready, later.at(RecordingFile.Log, now + Files.FILE_MS * 2))
        assertTrue(later.current.files.queue.isEmpty() && later.current.files.deadline() == null)
        // Asking twice queues nothing new.
        assertEquals(later, later.requestFiles(drive, 0..0, listOf(RecordingFile.Road), now + Files.FILE_MS * 2))
    }

    @Test fun aLostLinkHoldsTheQueueWhereItWas() {
        val half = now + Files.FILE_MS / 2
        val asked = seed.requestFiles(drive, 0..1, listOf(RecordingFile.Road), now)
        val offline = asked.settle(half).vehicle { it.link(ConnectionState.Offline, half) }.settle(half)
        assertEquals(QueueHold.Offline, offline.current.queueHold)
        assertEquals(FileState.Pending, offline.at(RecordingFile.Road, half + 60_000))
        val cellular = offline.vehicle { it.link(ConnectionState.Lte, half + 60_000) }.settle(half + 60_000)
        assertEquals(QueueHold.Cellular, cellular.current.queueHold)
        assertEquals(FileState.Paused, cellular.at(RecordingFile.Road, half + 90_000))
        val back = cellular.vehicle { it.link(ConnectionState.Local, half + 90_000) }.settle(half + 90_000)
        assertEquals(FileState.Uploading(50), back.at(RecordingFile.Road, half + 90_000))
        assertEquals(2, back.current.files.rows(half + 90_000, null).size)
        val one = back.cancelFile(FileRequest(drive.id, 1, RecordingFile.Road).key, half + 90_000)
        assertEquals(FileState.OnDevice, one.at(RecordingFile.Road, half + 90_000, 1))
        assertEquals(FileState.Uploading(50), one.at(RecordingFile.Road, half + 90_000))
        assertTrue(one.cancelFiles().current.files.queue.isEmpty())
    }

    @Test fun allLogsAndAllFilesSkipWhatIsMissingOrAlreadyThere() {
        val logs = seed.requestFiles(drive, 0 until drive.segments, listOf(RecordingFile.Log), now)
        assertEquals(drive.segments, logs.current.files.queue.size)
        val kept = seed.history.first { it.preserve }
        assertEquals(FileState.Ready, seed.current.fileState(kept, 0, RecordingFile.Road, now))
        assertEquals(seed, seed.requestFiles(kept, 0..3, RecordingFile.entries, now))
        val all = seed.history.map { d -> RecordingFile.entries.map { seed.current.fileState(d, 0, it, now) } }
        assertTrue(all.any { FileState.Missing in it } && all.any { FileState.Missing !in it })
    }

    @Test fun aDeviceKeepsOnlySoManyDrives() {
        assertEquals(100, Garage.demo[0].preserveLimit)
        assertEquals(10, Garage.demo[1].preserveLimit)
        val rav4 = seed.select(Garage.demo[1].id).let { s ->
            s.copy(drives = s.drives + (0 until 12).map { s.history.first().copy(id = "extra-$it", preserve = false) })
        }
        val full = rav4.history.filter { !it.preserve }.fold(rav4) { s, d -> s.preserve(d.id, true) }
        assertEquals(10, full.preserved)
        assertFalse(full.canPreserve)
        val freed = full.preserve(full.history.first { it.preserve }.id, false)
        assertEquals(9, freed.preserved)
        assertTrue(freed.canPreserve)
    }
}
