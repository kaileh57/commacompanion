package app.comma.ui

import kotlinx.coroutines.delay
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

/** How often the open picker looks again, and how old a fix may be before it does: under the 60 s a car route allows. */
private const val REFRESH_MS = 15_000L
private const val REFRESH_AGE_MS = 30_000L

/**
 * Ask where the phone is the first time the picker opens, and keep the fix fresh while it stays open, so a place picked
 * a minute in still routes the car from here. A phone allowed only Approximate is asked once more for Precise.
 */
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
        val allowed = Whereabouts.allowed(context)
        // An answer to the dialog looks for the phone itself.
        val asking = if (!allowed && !prefs.getBoolean("located", false)) {
            prefs.edit { putBoolean("located", true) }
            true
        } else if (allowed && osm && !Whereabouts.fine(context) && !prefs.getBoolean("precise-asked", false)) {
            prefs.edit { putBoolean("precise-asked", true) }
            true
        } else false
        if (asking) request.launch(Whereabouts.permissions)
        // With a Google key, one look per open: a moved fix re-runs the search, which on a timer would spend.
        if (!osm) {
            if (!asking) Whereabouts.find(context)
            return@LaunchedEffect
        }
        while (true) {
            if (Whereabouts.allowed(context)) Whereabouts.find(context, REFRESH_AGE_MS)
            delay(REFRESH_MS)
        }
    }
}
