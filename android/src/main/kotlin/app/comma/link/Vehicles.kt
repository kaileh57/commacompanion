package app.comma.link

import app.comma.CompanionApp
import app.comma.core.*
import kotlinx.serialization.json.*

/** The paired comma's place in the garage: added on pairing, named after the car once the comma says which. */
internal object Vehicles {
    fun id(grant: CommaGrant) = grant.dongleId?.takeIf { it.isNotBlank() && it != "UnregisteredDevice" }
        ?: grant.serial ?: "comma-" + grant.static.take(8)

    fun add(app: CompanionApp, grant: CommaGrant) {
        val car = VehicleState(id(grant), grant.name, grant.serial.orEmpty(),
            CarParams("", 0, "Torque", "openpilot", null, false, 0), ConnectionState.Local, "", ble = true)
        app.edit { state ->
            val kept = state.fleet.filterNot { it.ble }
            val fleet = kept + car
            if (state.driving) state else state.copy(fleet = fleet, selected = car.id)
        }
    }

    /** Reads `CarPlatformBundle`, written when the car's platform is known, for the car's name and body. */
    suspend fun learn(app: CompanionApp, s: Session) = runCatching {
        val values = s.call("params.get", buildJsonObject { putJsonArray("keys") { add("CarPlatformBundle") } })
            .jsonObject["values"]?.jsonObject
        val bundle = values?.get("CarPlatformBundle") as? JsonObject ?: return@runCatching
        fun word(key: String) = (bundle[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        val name = word("name") ?: word("platform") ?: return@runCatching
        val platform = word("platform") ?: name
        app.edit { state ->
            state.copy(fleet = state.fleet.map {
                if (it.ble) it.copy(name = name.take(NAME_MAX), params = it.params.copy(platform = platform)) else it
            })
        }
    }

    /** The car the comma reports in its status, when it has driven one: the name and body follow it. */
    fun named(app: CompanionApp, status: NavStatus?) {
        val car = status?.vehicle?.takeIf { it.fingerprint.isNotBlank() || it.name.isNotBlank() } ?: return
        val name = car.name.ifBlank { car.fingerprint }.take(NAME_MAX)
        val platform = car.fingerprint.ifBlank { car.name }
        app.edit { state ->
            if (state.fleet.none { it.ble && (it.name != name || it.params.platform != platform) }) state
            else state.copy(fleet = state.fleet.map {
                if (it.ble) it.copy(name = name, params = it.params.copy(platform = platform)) else it
            })
        }
    }

    /** The garage row shows whether the comma is in reach. */
    fun reach(app: CompanionApp, link: Link) {
        val connection = if (link is Link.Connected) ConnectionState.Local else ConnectionState.Offline
        app.edit { state ->
            if (state.fleet.none { it.ble && it.connection != connection }) state
            else state.copy(fleet = state.fleet.map {
                if (it.ble) it.copy(connection = connection, seen = System.currentTimeMillis()) else it
            })
        }
    }

    fun remove(app: CompanionApp) = app.edit { state ->
        if (state.driving) state else {
            val fleet = state.fleet.filterNot { it.ble }.ifEmpty { Garage.demo }
            state.copy(fleet = fleet, selected = if (fleet.any { it.id == state.selected }) state.selected else fleet.first().id)
        }
    }

    private const val NAME_MAX = 32
}
