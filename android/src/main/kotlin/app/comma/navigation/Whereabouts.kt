package app.comma.navigation

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.location.LocationRequest
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.location.LocationManagerCompat
import app.comma.core.Point
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Where the phone is, which is where the car is taken to be parked. It is read once each time the
 * destination picker opens, only while the app is in front, and never stored.
 */
internal object Whereabouts {
    private const val WAIT_MS = 6_000L
    /** Fixes closer together than this are the same parking spot. */
    private const val SAME_SPOT = 30.0
    private const val PRECISE_M = 30f
    const val PRECISE_MS = 60_000L
    val permissions = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    /** The last fix, or null until the phone allows one and finds it. */
    var point by mutableStateOf<Point?>(null)
        private set

    /** True once the phone has answered, with a fix or without. */
    var settled by mutableStateOf(false)
        private set

    /** How sure and how recent the last fix was, for routing a car from the phone. */
    private var accuracy by mutableStateOf<Float?>(null)
    /** When the last fix was taken. */
    var fixedAt by mutableStateOf(0L)
        private set

    /** The phone's fix when it is fresh and within [PRECISE_M], or null: a car judges a route's start against it. */
    fun precise(now: Long = System.currentTimeMillis()) =
        point?.takeIf { now - fixedAt < PRECISE_MS && (accuracy ?: Float.MAX_VALUE) <= PRECISE_M }

    fun allowed(context: Context) =
        permissions.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /** Precise location allowed, which a route for the car needs; Approximate alone is kilometres out. */
    fun fine(context: Context) =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Why the picker waits for the car rather than routing from the phone. */
    fun waiting(context: Context) = when {
        !LocationManagerCompat.isLocationEnabled(context.getSystemService(LocationManager::class.java)) ->
            "Location off · waiting for the car"
        allowed(context) && !fine(context) -> "Precise location off · waiting for the car"
        else -> "Waiting for the car’s position"
    }

    /** Looks for a fix newer than [freshMs] and within [PRECISE_M], unless the last one already is. */
    @SuppressLint("MissingPermission")
    suspend fun find(context: Context, freshMs: Long = PRECISE_MS) {
        if (allowed(context)) runCatching {
            val manager = context.getSystemService(LocationManager::class.java)
            val on = manager.getProviders(true)
            val last = on.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
            val fused = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) LocationManager.FUSED_PROVIDER else null
            val best = listOfNotNull(fused, LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .firstOrNull { it in on }
            // A fix too old or too vague to route the car from asks for a new one, as precise() would refuse it.
            val stale = last == null || System.currentTimeMillis() - last.time > freshMs ||
                !last.hasAccuracy() || last.accuracy > PRECISE_M
            val fresh = if (stale && best != null) withTimeoutOrNull(WAIT_MS) { now(manager, best) } else null
            // A coarse first answer, Wi-Fi before GPS has warmed up say, does not displace a fix the car can use.
            val usable = listOfNotNull(fresh, last).firstOrNull {
                it.hasAccuracy() && it.accuracy <= PRECISE_M && System.currentTimeMillis() - it.time < PRECISE_MS
            }
            // Nor does it replace a fix still precise: the picker's route would drop for a worse one.
            (usable ?: (fresh ?: last).takeIf { precise() == null })?.let { fix ->
                val next = Point.at(fix.latitude, fix.longitude)
                accuracy = if (fix.hasAccuracy()) fix.accuracy else null
                fixedAt = fix.time
                if (point?.let { it.distance(next) < SAME_SPOT } != true) point = next
            }
        }
        settled = true
    }

    @SuppressLint("MissingPermission")
    private suspend fun now(manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { waiting ->
            val signal = CancellationSignal()
            waiting.invokeOnCancellation { signal.cancel() }
            // The fused provider answers a plain request from Wi-Fi and cell, rarely within PRECISE_M: ask for GPS.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val sharp = LocationRequest.Builder(0).setQuality(LocationRequest.QUALITY_HIGH_ACCURACY)
                    .setDurationMillis(WAIT_MS).build()
                manager.getCurrentLocation(provider, sharp, signal, Runnable::run) { waiting.resume(it) }
            } else LocationManagerCompat.getCurrentLocation(manager, provider, signal, Runnable::run) { waiting.resume(it) }
        }
}
