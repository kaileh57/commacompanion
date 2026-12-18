package app.comma.ui

import kotlinx.coroutines.launch
import app.comma.navigation.Maps
import app.comma.navigation.Whereabouts
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import app.comma.core.*

/** The panel belongs to the screen. Only a confirmed setup becomes a persisted trip. */
@Stable
internal class DrivePicker {
    var open by mutableStateOf(false)
    var setup by mutableStateOf(DriveSetup())
    var bounds by mutableStateOf(Rect.Zero)
    var requesting by mutableStateOf(false)
    /** True while the real route to the chosen place is still being fetched. */
    var searching by mutableStateOf(false)
    /** One search conversation, as the place service counts it. */
    var session = java.util.UUID.randomUUID().toString()

    /** Closed, the button opens the picker. Open, it starts the drive once a place is picked and routed. */
    fun startable(state: CompanionState) = if (open) setup.ready(state) && !searching else setup.free(state)

    fun show() {
        session = java.util.UUID.randomUUID().toString()
        bounds = Rect.Zero
        setup = DriveSetup()
        open = true
    }

    companion object {
        val saver = listSaver<DrivePicker, Any>(
            save = {
                val dest = it.setup.choice
                listOf(it.open, it.setup.query, dest?.name.orEmpty(), dest?.detail.orEmpty(),
                    dest?.variant ?: 0, it.requesting, dest?.id.orEmpty())
            },
            restore = {
                DrivePicker().apply {
                    open = it[0] as Boolean
                    val name = it[2] as String
                    setup = DriveSetup(it[1] as String, if (name.isBlank()) null
                        else Place(name, it[3] as String, it[4] as Int, (it[6] as String).ifEmpty { null }))
                    requesting = it[5] as Boolean
                }
            }
        )
    }
}

@Composable
internal fun rememberDrivePicker() = rememberSaveable(saver = DrivePicker.saver) { DrivePicker() }

/** Ask once after touchdown so the dialog never interrupts the flight or gates navigation. */
@Composable
internal fun RequestDriveNotifications(picker: DrivePicker, landed: Boolean) {
    val context = LocalContext.current
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(landed, picker.requesting) {
        if (!landed || !picker.requesting) return@LaunchedEffect
        picker.requesting = false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) return@LaunchedEffect
        val prefs = context.getSharedPreferences("guidance-ui", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("prompted", false)) {
            prefs.edit { putBoolean("prompted", true) }
            request.launch(permission)
        }
    }
}

/** Ask where the phone is the first time the picker opens, and look again each time it opens after. */
@Composable
internal fun RequestLocation(picker: DrivePicker, osm: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        scope.launch { Whereabouts.find(context) }
    }
    LaunchedEffect(picker.open) {
        // Without real streets there is nothing a location could change; a paired comma always routes on real ones.
        if (!picker.open || !Maps.live && !osm) return@LaunchedEffect
        val prefs = context.getSharedPreferences("guidance-ui", Context.MODE_PRIVATE)
        if (Whereabouts.allowed(context) || prefs.getBoolean("located", false)) Whereabouts.find(context)
        else {
            prefs.edit { putBoolean("located", true) }
            request.launch(Whereabouts.permissions)
        }
    }
}
