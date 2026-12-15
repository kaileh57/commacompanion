package app.comma.drives

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import app.comma.R
import app.comma.core.*
import app.comma.ui.*
import kotlin.math.*

@Composable
internal fun PlaybackControls(replay: Replay) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val small = maxWidth < Space.hit * 5 + Space.row * LocalDensity.current.fontScale
        val time by remember(replay) { derivedStateOf { replay.time / 1000L } }
        val stamp = (time * 1000).playbackTime()
        Column {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                DriveIcon(R.drawable.ic_back_ten, "Back 10 seconds") { replay.seek(replay.time - 10_000) }
                Box(Modifier.size(Space.hit).background(colors.text, CircleShape)
                    .driveClick(click = replay::toggle), Alignment.Center) {
                    Glyph(if (replay.playing) R.drawable.ic_pause else R.drawable.ic_play, colors.bg,
                        description = if (replay.playing) "Pause" else "Play")
                }
                DriveIcon(R.drawable.ic_forward_ten, "Forward 10 seconds") { replay.seek(replay.time + 10_000) }
                if (!small) Label(stamp, Type.label)
                val speed = if (replay.speed < 1f) "0.5x" else "${replay.speed.toInt()}x"
                Box(Modifier.sizeIn(minWidth = Space.hit, minHeight = Space.hit)
                    .semantics { contentDescription = "Playback speed" }.driveClick(click = replay::changeSpeed),
                    Alignment.Center) { Label(speed, Type.action) }
                DriveIcon(if (replay.muted) R.drawable.ic_volume_x else R.drawable.ic_volume_2,
                    if (replay.muted) "Unmute" else "Mute") { replay.muted = !replay.muted }
            }
            if (small) Label(stamp, Modifier.padding(top = Space.sm), Type.label)
        }
    }
}

@Composable
internal fun PlayheadStatus(drive: Drive, metric: Boolean, replay: Replay, bookmark: (Int, Boolean) -> Unit) {
    val sample by remember(replay) { derivedStateOf { replay.time / 100 } }
    val time = sample * 100
    val fraction = time.toFloat() / drive.durationMs.coerceAtLeast(1L)
    val state = drive.stateAt(fraction)?.label ?: "Manual"
    val stamp = (fraction * Timeline.CLIP_MS).roundToInt().coerceAtMost(Timeline.CLIP_MS.toInt() - 1)
    val mark = drive.bookmarks.firstOrNull { abs(it - stamp) <= Timeline.CLIP_MS / (drive.durationSec.coerceAtLeast(1) * 2L) }
    val mph = Timeline.sample(stamp.toLong()).mph
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label("${speed(mph, metric)} · $state", Modifier.weight(1f), Type.label, colors.muted)
        DriveIcon(if (mark != null) R.drawable.ic_bookmark_check else R.drawable.ic_bookmark,
            if (mark != null) "Remove bookmark" else "Bookmark") {
            bookmark(mark ?: stamp, mark == null)
        }
    }
}
