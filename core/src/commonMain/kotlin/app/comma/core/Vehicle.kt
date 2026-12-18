package app.comma.core

import kotlinx.serialization.Serializable

enum class Theme(val label: String) {
    Obsidian("Obsidian"), Daylight("Daylight"), Blueprint("Blueprint"), Amber("Amber Mono"), Auto("Auto")
}

enum class Body { Prius, Sedan, Hatchback, Suv, Truck, Van }

fun bodyFor(platform: String): Body {
    val key = platform.uppercase()
    return when {
        "PRIUS" in key && "V " !in key -> Body.Prius
        listOf("F150", "F-150", "RAM", "RIDGELINE", "TACOMA").any(key::contains) -> Body.Truck
        listOf("ODYSSEY", "SIENNA", "PACIFICA", "CARNIVAL").any(key::contains) -> Body.Van
        listOf("RAV4", "CR-V", "CRV", "SUV", "FORESTER", "IONIQ 5", "OUTBACK").any(key::contains) -> Body.Suv
        listOf("BOLT", "GOLF", "LEAF", "HATCH").any(key::contains) -> Body.Hatchback
        else -> Body.Sedan
    }
}

enum class ConnectionState(val label: String, val latency: Int?) {
    Local("Local", 4), Lte("LTE", 84), Offline("Offline", null);
    val summary get() = latency?.let { "$label · $it ms" } ?: label
}

@Serializable
data class CarParams(
    val platform: String,
    val minSteerMph: Int,
    val lateral: String,
    val longitudinal: String,
    val radar: String?,
    val blindSpot: Boolean,
    val epsTorque: Int,
    val chestnut: Boolean = false,
    val roadSigns: Boolean = false,
)

data class Signal(val name: String, val value: String, val source: String, val raw: String)

fun CarParams.signals(): List<Signal> = buildList {
    add(Signal("Steering", "$minSteerMph mph · $lateral", "minSteerSpeed", "${minSteerMph * 447 / 1000.0} m/s"))
    add(Signal("Longitudinal", longitudinal, "longitudinalControl", longitudinal))
    radar?.let { add(Signal("Radar", it, "radarUnavailable", "false")) }
    if (blindSpot) add(Signal("Blind spot", "CAN BSM", "enableBsm", "true"))
    if (roadSigns) add(Signal("Road signs", "Factory RSA", "roadSignAssist", "true"))
    add(Signal("EPS torque", "$epsTorque units", "STEER_MAX", epsTorque.toString()))
    if (chestnut) add(Signal("Tiny Chestnut", "External GPU", "chestnut.connected", "true"))
    add(Signal("Fingerprint", platform, "carFingerprint", platform))
}

@Serializable
data class VehicleState(
    val id: String,
    val name: String,
    val serial: String,
    val params: CarParams,
    val connection: ConnectionState,
    val model: String,
    val prime: Boolean = false,
    val bigModel: Boolean = false,
    val nnlc: Boolean = false,
    val dec: Boolean = true,
    val sshUser: String = "",
    val agnos: String = "13.2",
    val upload: Upload = Upload(),
    val job: DeviceJob? = null,
    val snapshotAt: Long? = null,
    val seen: Long? = null,
    val files: Files = Files(),
    /** A real comma paired over sunnypilot's Bluetooth link. Everything else in the garage is a demo. */
    val ble: Boolean = false,
) {
    val body get() = bodyFor(params.platform)
    val branch get() = if (params.chestnut) "dev-chestnut" else "release"
    val models get() = if (params.chestnut) listOf("Driving Pearl", "Fairy Tale v1.1", "Blue Diamond")
                       else listOf("Driving Pearl", "Blue Diamond")
    val online get() = connection != ConnectionState.Offline
    val temperature get() = if (online) "48 °C" else "Last · 32 °C"
    val battery get() = if (online) "12.4 V" else "Last · 12.1 V"
    val storage get() = if (params.chestnut) "72 / 128 GB" else "38 / 128 GB"
}

object Garage {
    val demo = listOf(
        VehicleState("c4a08016b71e6a01", "2016 Prius", "C4-016-842",
            CarParams("TOYOTA PRIUS 2016", 0, "Torque", "Smart DSU", "Denso", false, 1500, true),
            ConnectionState.Local, "Driving Pearl", prime = true, bigModel = true, nnlc = true),
        VehicleState("c4b05322d10a8830", "2022 RAV4", "C4-022-157",
            CarParams("TOYOTA RAV4 2022", 0, "Torque", "openpilot", "Denso", true, 1500, roadSigns = true),
            ConnectionState.Lte, "Blue Diamond"),
        VehicleState("c4c05820adb83321", "2020 Civic", "C4-020-302",
            CarParams("HONDA CIVIC 2020", 12, "Torque", "Factory ACC", "Bosch", false, 4096),
            ConnectionState.Offline, "Driving Pearl")
    )
    val discoveries = listOf(
        "2023 Bolt" to CarParams("CHEVROLET BOLT EUV", 6, "Torque", "openpilot", null, true, 300),
        "2022 F-150" to CarParams("FORD F150", 0, "Angle", "openpilot", "Delphi", true, 180),
        "2021 Sienna" to CarParams("TOYOTA SIENNA", 0, "Torque", "Factory ACC", "Denso", true, 1500)
    ).mapIndexed { i, (name, params) ->
        VehicleState("d40080310110a00$i", name, "C4-03$i-304", params, ConnectionState.Local, "Driving Pearl")
    }
}
