package app.comma.drives

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*

@Composable
internal fun FilesSheet(drive: Drive, replay: Replay, car: VehicleState, app: CompanionApp, close: () -> Unit) {
    var queue by rememberSaveable { mutableStateOf(false) }
    val selection = remember(drive.id, replay.time, replay.window) { FileSelection(drive, replay.time, replay.window) }
    DriveSheet(close, scrolling = !queue) { dismiss ->
        val now = if (car.files.started == null) System.currentTimeMillis() else nowMillis(250)
        if (queue) {
            QueuePanel(car, app, now) { queue = false }
        } else {
            SheetTitle("Files", "Segment ${selection.segment}")
            fun transfer(range: IntRange, files: List<RecordingFile>, state: FileState) {
                when (state) {
                    FileState.Ready -> {
                        app.download(drive, range, files)
                        dismiss()
                    }
                    FileState.OnDevice -> {
                        val start = System.currentTimeMillis()
                        app.edit { it.requestFiles(drive, range, files, start) }
                    }
                    else -> Unit
                }
            }
            RecordingFile.entries.forEach { file ->
                val state = car.fileState(drive, selection.segment, file, now)
                FileLine(file.label, state) {
                    transfer(selection.segment..selection.segment, listOf(file), state)
                }
            }
            Spacer(Modifier.height(Space.xl))
            Label(selection.label, Type.label, colors.muted)
            selection.batches(car, now).forEach { batch ->
                FileLine(batch.label, batch.state) { transfer(selection.range, batch.files, batch.state) }
            }
            Spacer(Modifier.height(Space.xl))
            Row(Modifier.fillMaxWidth().heightIn(min = Space.row).driveClick { queue = true },
                verticalAlignment = Alignment.CenterVertically) {
                Label("Upload queue", modifier = Modifier.weight(1f))
                val count = car.files.rows(now, car.queueHold).size
                if (count > 0) Label(count.toString(), Modifier.padding(end = Space.md), Type.label, colors.muted)
                Glyph(R.drawable.ic_chevron_right, colors.muted, Space.lg)
            }
        }
    }
}

@Composable
private fun FileLine(title: String, state: FileState, click: () -> Unit) {
    val action = state == FileState.Ready || state == FileState.OnDevice
    val modifier = if (action) Modifier.driveClick(click = click) else Modifier
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = Space.row).then(modifier),
        contentAlignment = Alignment.CenterStart) {
        if (maxWidth / LocalDensity.current.fontScale < 300.dp) {
            Column(Modifier.padding(vertical = Space.sm)) {
                Text(title, style = Type.body, color = colors.text)
                Text(state.label, style = Type.label, color = colors.muted)
            }
        } else Row(verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Text(title, Modifier.weight(1f), style = Type.body, color = colors.text)
            Label(state.label, Type.label, if (action) colors.text else colors.muted)
        }
    }
}

@Composable
private fun QueuePanel(car: VehicleState, app: CompanionApp, now: Long, back: () -> Unit) {
    val rows = car.files.rows(now, car.queueHold)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        DriveIcon(R.drawable.ic_arrow_left, "Back to files", click = back)
        Label("Upload queue", Type.title)
    }
    car.queueHold?.let { Label(it.label, Modifier.padding(top = Space.lg), Type.body, colors.muted) }
    Spacer(Modifier.height(Space.xl))
    if (rows.isEmpty()) Label("No uploads", Type.label, colors.muted)
    else {
        DriveAction("Cancel all", Modifier.fillMaxWidth(), primary = true) { app.edit { it.cancelFiles() } }
        Spacer(Modifier.height(Space.lg))
    }
    LazyColumn(Modifier.fillMaxWidth()) {
        items(rows, key = { it.request.key }) { (request, state) ->
            Row(Modifier.fillMaxWidth().heightIn(min = Space.row), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                Column(Modifier.weight(1f)) {
                    Text(request.file.label, style = Type.body, color = colors.text)
                    Label("Segment ${request.segment}", Type.detail, colors.muted)
                }
                Label(state.label, Type.label, colors.muted)
                DriveIcon(R.drawable.ic_x, "Cancel ${request.file.label}, segment ${request.segment}") {
                    val at = System.currentTimeMillis()
                    app.edit { it.cancelFile(request.key, at) }
                }
            }
        }
    }
}
