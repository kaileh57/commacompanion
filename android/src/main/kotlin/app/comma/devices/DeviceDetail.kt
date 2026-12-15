package app.comma.devices

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*

@Composable
fun DeviceDetail(panel: Panel, state: CompanionState, app: CompanionApp, nav: Router, close: () -> Unit) {
    val v = state.current
    val ready = v.online && v.job == null
    fun job(type: JobType, target: String = "") {
        app.vehicle { it.startJob(type, System.currentTimeMillis(), target) }
        close()
    }
    when (panel) {
        Panel.Signal -> SignalDetail(state, nav)
        Panel.Connection -> {
            SheetTitle("Connection", "Simulated · ${v.name}")
            ConnectionState.entries.forEach { link ->
                Item(link.icon, link.label, when (link) {
                    ConnectionState.Local -> "Wi-Fi · 4 ms"
                    ConnectionState.Lte -> "Cloud · 84 ms"
                    ConnectionState.Offline -> "Disconnected"
                }, end = { CheckMark(link == v.connection) }) {
                    app.vehicle { it.link(link, System.currentTimeMillis()) }
                    close()
                }
            }
            if (!v.online) {
                Spacer(Modifier.height(Space.md))
                ActionButton("Wake", icon = R.drawable.ic_zap) {
                    app.vehicle { it.link(ConnectionState.Lte, System.currentTimeMillis()) }
                    close()
                }
            }
        }
        Panel.Prime -> {
            SheetTitle("comma prime", "Simulated subscription")
            Item(R.drawable.ic_cloud, "Cloud access", if (v.prime) "Active" else "Inactive")
            Item(R.drawable.ic_signal, "Cellular data", if (v.prime) "Included" else "Personal SIM")
            Spacer(Modifier.height(Space.lg))
            ActionButton(if (v.prime) "Cancel plan" else "Activate", secondary = v.prime) {
                app.vehicle { it.copy(prime = !it.prime) }
                close()
            }
        }
        Panel.Network -> {
            SheetTitle("Cellular", v.connection.summary)
            Item(R.drawable.ic_signal, "eSIM", if (v.prime) "Prime · LTE" else "Personal · LTE")
            Item(R.drawable.ic_cloud, "APN", if (v.prime) "comma" else "internet")
            Item(R.drawable.ic_radio, "Signal", if (v.online) "−81 dBm" else "Unavailable")
        }
        Panel.Firehose -> Firehose(v, app)
        Panel.Ssh -> SshPanel(v, app, close)
        Panel.Pair -> PairPanel(state, app, close)
        Panel.Model -> {
            SheetTitle(if (v.params.chestnut) "Tiny Chestnut" else "Driving model",
                if (ready) v.branch else if (!v.online) "Offline" else "Device busy")
            v.models.forEach { model ->
                Item(R.drawable.ic_cpu, model, enabled = ready, end = { CheckMark(model == v.model) }) {
                    if (v.model != model) job(JobType.Model, model) else close()
                }
            }
        }
        Panel.Reboot, Panel.Update -> {
            val update = panel == Panel.Update
            SheetTitle(if (update) "Update AGNOS" else "Reboot device",
                if (update) "${v.agnos} → 13.3" else "${v.name} · comma four")
            ActionButton(if (update) "Update" else "Reboot", enabled = ready) {
                job(if (update) JobType.Update else JobType.Reboot)
            }
        }
        else -> Unit
    }
}

@Composable
private fun Firehose(v: VehicleState, app: CompanionApp) {
    val now = nowMillis()
    val upload = v.upload
    val done = upload.fraction(now) >= 1f
    SheetTitle("Firehose", "${upload.status(now)} · 2.4 GB")
    LinearProgressIndicator(progress = { upload.fraction(now) }, color = colors.active, trackColor = colors.pressed,
        modifier = Modifier.fillMaxWidth().height(Space.xs))
    Spacer(Modifier.height(Space.lg))
    Toggle(R.drawable.ic_wifi, "Wi-Fi only", upload.wifiOnly, "Block metered data") { wifiOnly ->
        app.vehicle { it.copy(upload = it.upload.copy(wifiOnly = wifiOnly)) }
    }
    Item(R.drawable.ic_cloud_upload, "Queue", "${12 - (12 * upload.fraction(now)).toInt()} segments")
    Spacer(Modifier.height(Space.md))
    ActionButton(if (done) "Queue again" else if (upload.enabled) "Pause" else "Start upload") {
        app.vehicle { it.copy(upload = if (done) Upload(true, it.upload.wifiOnly)
            else it.upload.copy(enabled = !it.upload.enabled)) }
    }
}

@Composable
private fun SshPanel(v: VehicleState, app: CompanionApp, close: () -> Unit) {
    var user by rememberSaveable { mutableStateOf(v.sshUser) }
    SheetTitle("SSH keys", "Simulated · GitHub")
    Entry(user, "GitHub username", R.drawable.ic_github, true) { user = it.trim().take(39) }
    Spacer(Modifier.height(Space.lg))
    ActionButton("Save", enabled = user.matches(Regex("[a-zA-Z0-9]+(-[a-zA-Z0-9]+)*"))) {
        app.vehicle { it.copy(sshUser = user) }
        close()
    }
    if (v.sshUser.isNotBlank()) {
        Item(R.drawable.ic_trash_2, "Remove keys", tint = colors.error) {
            app.vehicle { it.copy(sshUser = "") }
            close()
        }
    }
}

@Composable
private fun PairPanel(state: CompanionState, app: CompanionApp, close: () -> Unit) {
    var qr by rememberSaveable { mutableStateOf(false) }
    val available = Garage.discoveries.filterNot { candidate -> state.fleet.any { it.id == candidate.id } }
    SheetTitle("Pair comma", "Simulated · " + if (qr) "QR codes" else "Nearby devices")
    if (available.isEmpty()) {
        Item(R.drawable.ic_circle_check, "All paired", "${state.fleet.size} devices")
    } else {
        Item(if (qr) R.drawable.ic_bluetooth else R.drawable.ic_qr_code,
            if (qr) "Use Bluetooth" else "Use QR") { qr = !qr }
        Rule()
        available.forEach { device ->
            Item(if (qr) R.drawable.ic_scan_line else R.drawable.ic_bluetooth,
                device.name, if (qr) device.id else device.serial) {
                app.edit { it.pair(device) }
                close()
            }
        }
    }
}
