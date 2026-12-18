package app.comma

import android.app.Application
import androidx.datastore.core.*
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStore
import app.comma.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.InputStream
import java.io.OutputStream
import app.comma.link.CarLink
import app.comma.link.CarRide

private fun initial() = CompanionState(drives = seedDrives(System.currentTimeMillis()))

private object StateSerializer : Serializer<CompanionState> {
    override val defaultValue get() = initial()
    override suspend fun readFrom(input: InputStream): CompanionState = try {
        CompanionCodec.decode(input.readBytes().decodeToString())
    } catch (e: IllegalArgumentException) {
        throw CorruptionException("Invalid garage", e)
    }
    override suspend fun writeTo(t: CompanionState, output: OutputStream) {
        output.write(CompanionCodec.encode(t).encodeToByteArray())
    }
}

private val Application.store by dataStore("garage.json", StateSerializer,
    corruptionHandler = ReplaceFileCorruptionHandler { initial() })

class CompanionApp : Application() {
    val voice by lazy { app.comma.navigation.VoiceGuidance(this) }
    private var surfaces = 0
    fun attachGuidance() { surfaces++ }
    fun detachGuidance() { if (--surfaces == 0) voice.close() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val garage by lazy {
        store.data.stateIn(scope, SharingStarted.Eagerly, null)
    }
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)

    override fun onCreate() {
        super.onCreate()
        app.comma.navigation.Maps.attach(this)
        CarLink.attach(this)
        // Commit the initial timestamps once and resume any pending mock work after a cold start.
        edit { if (it.createdAt == 0L) it.copy(createdAt = System.currentTimeMillis()) else it }
        scope.launch(Dispatchers.Default) {
            val vehicle = garage.filterNotNull().first().current
            // Warming the cache is optional; a body that fails to parse must not take the process down.
            runCatching { app.comma.stage.VehicleMesh.load(assets, vehicle.body) }
        }
        scope.launch { garage.filterNotNull().map { it.routing }.distinctUntilChanged().collect { app.comma.navigation.Osm.server = it } }
        scope.launch {
            garage.filterNotNull().map { it.active != null }.distinctUntilChanged().collect { driving ->
                if (driving) DriveService.start(this@CompanionApp)
            }
        }
        scope.launch {
            garage.filterNotNull().collectLatest { state ->
                val deadline = state.fleet.flatMap { v ->
                    listOfNotNull(v.job?.let { it.start + it.duration }, v.files.deadline(),
                        v.upload.started?.let { it + Upload.TOTAL - v.upload.uploaded })
                }.minOrNull() ?: return@collectLatest
                delay((deadline - System.currentTimeMillis()).coerceAtLeast(0))
                edit { it }
            }
        }
    }

    fun edit(change: (CompanionState) -> CompanionState) {
        scope.launch {
            try {
                store.updateData {
                    val now = System.currentTimeMillis()
                    change(it.settle(now)).settle(now)
                }
            } catch (_: java.io.IOException) {
                messages.emit("Couldn’t save changes")
            }
        }
    }
    fun vehicle(change: (VehicleState) -> VehicleState) = edit { it.vehicle(change) }

    /** Ends the drive here and, on a paired comma, cancels its route there. */
    fun endTrip() {
        val trip = garage.value?.active ?: return
        CarLink.end(trip)
        val traveled = CarRide.traveled(trip)
        edit { it.finish(System.currentTimeMillis(), traveled) }
    }
    fun message(text: String) { messages.tryEmit(text) }
}
