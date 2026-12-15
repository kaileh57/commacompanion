package app.comma.drives

import android.content.*
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.comma.CompanionApp
import app.comma.core.*
import app.comma.ui.*

@Composable
internal fun MoreSheet(drive: Drive, state: CompanionState, app: CompanionApp, close: () -> Unit) {
    val context = LocalContext.current
    DriveSheet(close) { dismiss ->
        SheetTitle("More")
        SheetAction("Copy drive ID") {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard.setPrimaryClip(ClipData.newPlainText("Drive ID", drive.id))
            if (Build.VERSION.SDK_INT < 33) app.message("Drive ID copied")
            dismiss()
        }
        SheetAction("Share") {
            context.shareDrive(drive, state.metric)
            dismiss()
        }
        Spacer(Modifier.height(Space.xl))
        DriveSwitch("Public access", drive.public) { on ->
            app.edit { it.updateDrive(drive.id) { d -> d.copy(public = on) } }
        }
        DriveSwitch("Preserved", drive.preserve, drive.preserve || state.canPreserve) { keep ->
            app.edit { it.preserve(drive.id, keep) }
        }
        if (!state.canPreserve) Label("${state.current.preserveLimit} preserved drives", Type.detail, colors.muted)
    }
}

@Composable
internal fun SheetAction(label: String, click: () -> Unit) {
    Box(Modifier.fillMaxWidth().heightIn(min = Space.row).driveClick(click = click),
        contentAlignment = androidx.compose.ui.Alignment.CenterStart) { Label(label) }
}
