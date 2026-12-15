package app.comma.core

import kotlinx.serialization.Serializable

enum class JobType(val label: String) { Model("Model"), Reboot("Reboot"), Update("Update") }

@Serializable
data class DeviceJob(val type: JobType, val start: Long, val duration: Long, val target: String = "") {
    fun progress(now: Long) = ((now - start).toFloat() / duration).coerceIn(0f, 1f)
}

@Serializable
data class Upload(
    val enabled: Boolean = false,
    val wifiOnly: Boolean = true,
    val uploaded: Long = 0,
    val started: Long? = null,
) {
    fun elapsed(now: Long) = (uploaded + (started?.let { (now - it).coerceAtLeast(0) } ?: 0)).coerceAtMost(TOTAL)
    fun fraction(now: Long) = elapsed(now).toFloat() / TOTAL
    fun status(now: Long) = when {
        elapsed(now) == TOTAL -> "Complete"
        !enabled -> "Paused"
        started == null -> if (wifiOnly) "Wi-Fi wait" else "Offline"
        else -> "${(fraction(now) * 100).toInt()}%"
    }

    // Settle the previous interval at every transport/configuration boundary.
    fun sync(now: Long, link: ConnectionState): Upload {
        val ready = enabled && (link == ConnectionState.Local || !wifiOnly && link == ConnectionState.Lte)
        return when {
            elapsed(now) == TOTAL -> copy(enabled = false, uploaded = TOTAL, started = null)
            ready && started == null -> copy(started = now)
            !ready && started != null -> copy(uploaded = elapsed(now), started = null)
            else -> this
        }
    }
    companion object { const val TOTAL = 120_000L }
}

fun VehicleState.settle(now: Long): VehicleState {
    val complete = job?.takeIf { it.progress(now) >= 1f }
    return copy(
        model = if (complete?.type == JobType.Model) complete.target else model,
        agnos = if (complete?.type == JobType.Update) complete.target else agnos,
        job = if (complete != null) null else job,
        upload = upload.sync(now, connection),
        files = files.settle(now, queueHold == null),
    )
}

fun VehicleState.startJob(type: JobType, now: Long, target: String = ""): VehicleState {
    if (!online || job != null) return this
    val operation = when (type) {
        JobType.Model -> if (target in models && target != model) DeviceJob(type, now, 3_200, target) else return this
        JobType.Update -> if (agnos != "13.3") DeviceJob(type, now, 24_000, "13.3") else return this
        JobType.Reboot -> DeviceJob(type, now, 6_000)
    }
    return copy(job = operation)
}
