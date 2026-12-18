package app.comma.devices

import androidx.compose.animation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*

private val Signal.icon: Int get() = when (source) {
    "minSteerSpeed" -> R.drawable.ic_gauge
    "longitudinalControl" -> R.drawable.ic_car_front
    "radarUnavailable" -> R.drawable.ic_radar
    "enableBsm" -> R.drawable.ic_eye
    "roadSignAssist" -> R.drawable.ic_triangle_alert
    "STEER_MAX" -> R.drawable.ic_activity
    "chestnut.connected" -> R.drawable.ic_cpu
    else -> R.drawable.ic_scan_line
}

@Composable
fun AccessPage(state: CompanionState, nav: Router) {
    val v = state.current
    ScrollPage {
        Label(v.name, Type.label, colors.muted)
        Spacer(Modifier.height(Space.sm))
        v.params.signals().forEachIndexed { i, signal ->
            key(signal.source) {
                Item(signal.icon, signal.name, signal.value) { nav.signal = i; nav.open(Panel.Signal) }
                Rule()
            }
        }
    }
}

@Composable
fun SignalDetail(state: CompanionState, nav: Router) {
    val v = state.current
    val signal = v.params.signals().getOrElse(nav.signal) { v.params.signals().first() }
    SheetTitle(signal.name, v.name)
    Item(R.drawable.ic_activity, "Signal", if (v.online) "Healthy · ${v.connection.latency} ms" else "Last known")
    Item(R.drawable.ic_database, "carParams", signal.source)
    Item(R.drawable.ic_sliders_horizontal, "Value", signal.raw)
    if (signal.source == "carFingerprint") {
        Item(R.drawable.ic_waypoints, "CAN fingerprint",
            if (v.body == Body.Prius) "0x260 · 0x2E4 · 0x343" else "0x1D2 · 0x224 · 0x396")
    }
    if (signal.source == "chestnut.connected") Item(R.drawable.ic_cpu, "Model", v.model) { nav.open(Panel.Model) }
}

@Composable
fun DevicePage(state: CompanionState, app: CompanionApp, nav: Router) {
    val v = state.current
    val ready = v.online && v.job == null
    if (v.ble) return CommaPage(v, nav)
    ScrollPage {
        Item(v.connection.icon, v.name, "comma four · ${v.connection.summary}") { nav.open(Panel.Connection) }
        Rule()
        Item(R.drawable.ic_crown, "Prime", if (v.prime) "Active" else "Inactive") { nav.open(Panel.Prime) }
        Rule()
        Item(R.drawable.ic_signal, "eSIM & APN", if (v.online) "Registered" else "Offline") { nav.open(Panel.Network) }
        Rule()
        val now = if (v.upload.started != null || v.job != null) nowMillis() else 0L
        Item(R.drawable.ic_cloud_upload, "Firehose", v.upload.status(now)) { nav.open(Panel.Firehose) }
        if (v.upload.enabled) LinearProgressIndicator(progress = { v.upload.fraction(now) },
            Modifier.fillMaxWidth(), color = colors.active, trackColor = colors.raised)
        Section(if (v.params.chestnut) "sunnypilot" else "openpilot")
        Item(R.drawable.ic_cpu, "Driving model", v.model, ready) { nav.open(Panel.Model) }
        Rule()
        if (v.params.chestnut) {
            Toggle(R.drawable.ic_layers, "Big model", v.bigModel, enabled = ready) { value ->
                app.vehicle { it.copy(bigModel = value) }
            }
            Rule()
            Toggle(R.drawable.ic_waypoints, "NNLC", v.nnlc, "Neural steering", ready) { value ->
                app.vehicle { it.copy(nnlc = value) }
            }
            Rule()
        }
        if (v.params.longitudinal != "Factory ACC") {
            Toggle(R.drawable.ic_gauge, "DEC", v.dec, "Dynamic experimental", ready) { value ->
                app.vehicle { it.copy(dec = value) }
            }
            Rule()
        }
        Item(R.drawable.ic_key_round, "SSH keys", v.sshUser.ifEmpty { "None" }, ready) { nav.open(Panel.Ssh) }
        Section("Hardware")
        Item(R.drawable.ic_hard_drive, "Storage", v.storage)
        Rule()
        Item(R.drawable.ic_zap, "12 V battery", v.battery)
        Rule()
        Item(R.drawable.ic_thermometer, "Thermals", v.temperature)
        Rule()
        Item(R.drawable.ic_git_branch, "Branch", v.branch)
        Rule()
        Item(R.drawable.ic_scan, "Dongle ID", v.id)
        Rule()
        Item(R.drawable.ic_tablet_smartphone, "Serial", v.serial)
        Rule()
        Item(R.drawable.ic_download, "AGNOS", "${v.agnos} · " + if (v.agnos == "13.3") "Current" else "Update available",
            ready && v.agnos != "13.3") { nav.open(Panel.Update) }
        Rule()
        Item(R.drawable.ic_power, "Reboot", "comma four", ready, colors.error) { nav.open(Panel.Reboot) }
        v.job?.let { job ->
            Section("${job.type.label} · ${(job.progress(now) * 100).toInt()}%")
            LinearProgressIndicator({ job.progress(now) }, Modifier.fillMaxWidth(), color = colors.active)
        }
    }
}
