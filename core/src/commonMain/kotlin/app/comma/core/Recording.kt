package app.comma.core

import kotlinx.serialization.Serializable

/**
 * What a recorded drive holds beyond its summary: where it went, what happened along it, and its
 * files. A real device and the comma API supply these; the demo derives them from the drive so
 * every screen shows the same stable data. Positions along a drive are fractions from 0 to 1.
 */
enum class EventKind(val label: String) {
    Engaged("Engaged"), Overriding("Overriding"), Prompt("Alert"), Critical("Critical alert"), Bookmark("Bookmark")
}

data class DriveEvent(val kind: EventKind, val start: Float, val end: Float)

val Drive.durationMs get() = durationSec * 1000L

/** In drawing order. Stretches with no event are driven by hand. Built once per drive. */
val Drive.events: List<DriveEvent> get() = recorded

/**
 * The demo's stand-in for a drive's log: openpilot holds the car for the drive's engaged share, split
 * by a few stretches of hand driving that differ from drive to drive but never change for one drive.
 */
internal fun Drive.record(): List<DriveEvent> {
    val random = kotlin.random.Random(id.hashCode())
    val manual = (100 - engagement.coerceIn(0, 100)) / 100f
    val gaps = List(2 + random.nextInt(3)) { 1 + random.nextFloat() }.let { w -> w.map { it / w.sum() * manual } }
    val runs = List(gaps.size + 1) { 1 + random.nextFloat() }.let { w -> w.map { it / w.sum() * (1 - manual) } }
    val spans = mutableListOf<DriveEvent>()
    var at = 0f
    runs.forEachIndexed { i, run ->
        spans += DriveEvent(EventKind.Engaged, at, (at + run).coerceAtMost(1f))
        at += run
        val gap = gaps.getOrNull(i) ?: return@forEachIndexed
        // The driver takes over by pressing through, after an alert, or on a hard drive after a critical one.
        when {
            i == gaps.lastIndex && engagement < CALM -> spans += DriveEvent(EventKind.Critical, at, at + gap * CRITICAL)
            i % 2 == 0 -> spans += DriveEvent(EventKind.Overriding, at, at + gap * OVERRIDE)
            else -> spans += DriveEvent(EventKind.Prompt, at, at + gap * ALERT)
        }
        at += gap
    }
    val second = 1f / durationSec.coerceAtLeast(1)
    val marks = bookmarks.map { it.toFloat() / Timeline.CLIP_MS }
        .map { DriveEvent(EventKind.Bookmark, it, (it + second).coerceAtMost(1f)) }
    return spans + marks
}

private const val CRITICAL = .15f
private const val OVERRIDE = .4f
private const val ALERT = .25f

/** The state under a playhead, or null while the driver has the car. Alerts win over engagement. */
fun Drive.stateAt(fraction: Float): EventKind? = events
    .filter { it.kind != EventKind.Bookmark && fraction >= it.start && fraction < it.end }
    .maxByOrNull { it.kind.ordinal }?.kind

/** The recorded path. A drive that followed real streets keeps them. */
val Drive.path: List<Point> get() = plan.points
val Drive.pathIsReal get() = route != null
fun Drive.pointAt(fraction: Float): Point =
    plan.let { it.at((fraction.coerceIn(0f, 1f) * it.durationMs).toLong()).position }

/** The device records in one-minute segments. */
val Drive.segments get() = ((durationSec + SEGMENT_S - 1) / SEGMENT_S).coerceAtLeast(1)
fun Drive.segmentAt(fraction: Float) = (fraction.coerceIn(0f, 1f) * durationSec / SEGMENT_S).toInt().coerceAtMost(segments - 1)

private const val SEGMENT_S = 60
private const val CALM = 85

enum class RecordingFile(val label: String, val log: Boolean = false) {
    Road("Road camera"), Wide("Wide road camera"), Driver("Driver camera"), Log("Log data", true)
}

/** What one file's row can offer. Exactly one of these at a time. */
sealed interface FileState {
    val label: String
    data object Ready : FileState { override val label get() = "Download" }
    data object OnDevice : FileState { override val label get() = "Request upload" }
    data class Uploading(val percent: Int) : FileState { override val label get() = "$percent%" }
    data object Pending : FileState { override val label get() = "Pending" }
    data object Paused : FileState { override val label get() = "Paused" }
    data object Missing : FileState { override val label get() = "Not found" }
}

@Serializable
data class FileRequest(val drive: String, val segment: Int, val file: RecordingFile, val sentMs: Long = 0) {
    val key get() = "$drive/$segment/${file.name}"
}

data class QueueRow(val request: FileRequest, val state: FileState)

/** Why nothing in the queue is moving, as a banner. */
enum class QueueHold(val label: String) { Offline("Device offline"), Cellular("Paused on cellular") }

/**
 * One device's uploads: what has arrived and what is waiting, one file at a time in order.
 * [started] is when the head of the queue last began moving; null while the link cannot carry it.
 */
@Serializable
data class Files(
    val uploaded: Set<String> = emptySet(),
    val queue: List<FileRequest> = emptyList(),
    val started: Long? = null,
) {
    private fun moved(now: Long) = started?.let { (now - it).coerceAtLeast(0) } ?: 0

    /** The queue as it stands at [now]: finished files leave it, the head carries what is left over. */
    private fun walk(now: Long): Pair<List<FileRequest>, List<FileRequest>> {
        var budget = moved(now)
        val done = mutableListOf<FileRequest>()
        val left = mutableListOf<FileRequest>()
        queue.forEach { item ->
            val need = FILE_MS - item.sentMs
            when {
                left.isEmpty() && budget >= need -> { budget -= need; done += item }
                left.isEmpty() -> { left += item.copy(sentMs = item.sentMs + budget); budget = 0 }
                else -> left += item
            }
        }
        return done to left
    }

    /** Bank the progress made so far. Call at every change of link, queue or setting. */
    fun settle(now: Long, moving: Boolean): Files {
        val (done, left) = walk(now)
        return copy(uploaded = uploaded + done.map { it.key }, queue = left,
            started = if (moving && left.isNotEmpty()) now else null)
    }

    fun due(now: Long) = started != null && walk(now).first.isNotEmpty()
    /** True once a file is with comma, even before the state has been settled. */
    fun arrived(key: String, now: Long) = key in uploaded || walk(now).first.any { it.key == key }
    /** When the next file finishes, if anything is moving. */
    fun deadline() = started?.let { s -> queue.firstOrNull()?.let { s + FILE_MS - it.sentMs } }

    fun request(items: List<FileRequest>, now: Long, moving: Boolean): Files {
        val settled = settle(now, moving)
        val fresh = items.filter { it.key !in settled.uploaded && settled.queue.none { q -> q.key == it.key } }
        return settled.copy(queue = settled.queue + fresh).settle(now, moving)
    }

    fun cancel(key: String, now: Long, moving: Boolean) =
        settle(now, moving).let { it.copy(queue = it.queue.filter { q -> q.key != key }) }.settle(now, moving)

    fun cancelAll() = copy(queue = emptyList(), started = null)

    fun rows(now: Long, hold: QueueHold?): List<QueueRow> = walk(now).second.mapIndexed { i, item ->
        QueueRow(item, when {
            hold == QueueHold.Cellular -> FileState.Paused
            hold != null || i > 0 -> FileState.Pending
            else -> FileState.Uploading((item.sentMs * 100 / FILE_MS).toInt().coerceIn(0, 99))
        })
    }

    companion object { const val FILE_MS = 8_000L }
}

/** Uploads move on Wi-Fi, and on cellular only when the driver allows it. */
val VehicleState.queueHold get() = when {
    connection == ConnectionState.Offline -> QueueHold.Offline
    connection == ConnectionState.Lte && upload.wifiOnly -> QueueHold.Cellular
    else -> null
}

private fun Drive.recorded(file: RecordingFile) = file != RecordingFile.Driver || id.hashCode().mod(3) != 0

fun VehicleState.fileState(drive: Drive, segment: Int, file: RecordingFile, now: Long): FileState {
    val key = FileRequest(drive.id, segment, file).key
    return when {
        !drive.recorded(file) -> FileState.Missing
        // A preserved drive was uploaded whole.
        drive.preserve || files.arrived(key, now) -> FileState.Ready
        else -> files.rows(now, queueHold).firstOrNull { it.request.key == key }?.state ?: FileState.OnDevice
    }
}

/** Ask the device for files: one segment's file, or every log or every file across a span of segments. */
fun CompanionState.requestFiles(drive: Drive, segments: IntRange, kinds: List<RecordingFile>, now: Long): CompanionState {
    val wanted = segments.flatMap { s -> kinds.filter { drive.recorded(it) && !drive.preserve }.map { FileRequest(drive.id, s, it) } }
    return device { it.copy(files = it.files.request(wanted, now, it.queueHold == null)) }
}

fun CompanionState.cancelFile(key: String, now: Long) =
    device { it.copy(files = it.files.cancel(key, now, it.queueHold == null)) }

fun CompanionState.cancelFiles() = device { it.copy(files = it.files.cancelAll()) }

/** Uploads belong to the device, so they carry on during a ride. */
private fun CompanionState.device(change: (VehicleState) -> VehicleState) =
    copy(fleet = fleet.map { if (it.id == selected) change(it) else it })

/** How many drives a device may keep from being overwritten. */
val VehicleState.preserveLimit get() = if (prime) 100 else 10
val CompanionState.preserved get() = history.count { it.preserve }
val CompanionState.canPreserve get() = preserved < current.preserveLimit

/** Keep a drive, or let it go. Refused when the device already keeps as many as it may. */
fun CompanionState.preserve(id: String, keep: Boolean) =
    if (keep && !canPreserve) this else updateDrive(id) { it.copy(preserve = keep) }
