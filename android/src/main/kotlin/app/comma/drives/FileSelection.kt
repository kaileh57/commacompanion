package app.comma.drives

import app.comma.core.*

/** A selection ends just before its upper bound, so 0:00 through 1:00 selects one segment. */
internal class FileSelection(private val drive: Drive, time: Long, window: LongRange) {
    private fun at(ms: Long) = drive.segmentAt(ms.toFloat() / drive.durationMs.coerceAtLeast(1L))
    val segment = at(time)
    val range = at(window.first)..at(window.last - 1)
    val label = if (range.first == range.last) "Segment ${range.first}" else "Segments ${range.first}–${range.last}"

    class Batch(val label: String, val files: List<RecordingFile>, val state: FileState)

    fun batches(car: VehicleState, now: Long): List<Batch> {
        fun batch(title: String, files: List<RecordingFile>): Batch {
            val kinds = files.filter { car.fileState(drive, range.first, it, now) != FileState.Missing }
            val states = range.asSequence().flatMap { s -> kinds.asSequence().map { car.fileState(drive, s, it, now) } }
            var status: FileState = FileState.Ready
            for (state in states) {
                if (state == FileState.OnDevice) {
                    status = state
                    break
                }
                if (state is FileState.Uploading || status == FileState.Ready) status = state
            }
            return Batch(title, kinds, status)
        }
        return listOf(batch("All logs", listOf(RecordingFile.Log)), batch("All files", RecordingFile.entries))
    }
}
