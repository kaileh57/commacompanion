package app.comma.drives

import android.graphics.Bitmap
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*

@Composable
fun SnapshotPanel(state: CompanionState, app: CompanionApp) {
    val v = state.current
    val available = v.online && v.job == null
    val latest = remember(v.id) { if (available) System.currentTimeMillis() else v.snapshotAt }
    var stamp by remember(v.id) { mutableStateOf(latest) }
    LaunchedEffect(stamp) {
        val captured = stamp
        if (captured != null && available) app.vehicle { it.copy(snapshotAt = captured) }
    }
    SheetTitle("Snapshot", stamp?.let { date(it, "MMM d · h:mm:ss a") } ?: "Unavailable")
    val current = stamp
    if (current != null) {
        var frame by remember { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(current) {
            frame = runCatching { snapshot(app, current, Lens.Road) }.getOrNull()
            if (frame == null) app.message("Frame unavailable")
        }
        Crossfade(frame, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(Space.lg)).background(colors.bg), label = "Capture") { bitmap ->
            if (bitmap != null) Image(bitmap.asImageBitmap(), "Road snapshot", Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(Space.lg))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            if (available) RoundButton(R.drawable.ic_refresh_cw, "Retake") { stamp = System.currentTimeMillis() }
            ActionButton("Save", Modifier.weight(1f), R.drawable.ic_download, frame != null) {
                frame?.let { app.exportPicture(it, current) }
            }
        }
    } else Item(R.drawable.ic_wifi_off, "Camera offline", v.name)
}
