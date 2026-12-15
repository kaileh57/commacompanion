package app.comma

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import app.comma.core.Guidance
import app.comma.core.Trip
import app.comma.ui.distance
import app.comma.ui.duration
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull

/** Keeps turn-by-turn guidance alive while a drive is active and the phone UI is in the background. */
class DriveService : Service() {
    private val app get() = application as CompanionApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var shown: Pair<String, String>? = null
    private var guiding = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, "Drive guidance", NotificationManager.IMPORTANCE_LOW))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == END) app.edit { it.finish(System.currentTimeMillis()) }
        val state = app.garage.value
        val trip = state?.active
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        val first = if (trip == null) notification("Drive", "") else
            notification(trip, trip.frame(System.currentTimeMillis()), state.metric)
        ServiceCompat.startForeground(this, ID, first, type)
        if (!guiding) {
            guiding = true
            scope.launch { guide() }
        }
        return START_NOT_STICKY
    }

    private suspend fun guide() {
        app.attachGuidance()
        try {
            // The phone speaks the first cue itself once the drop-in has landed.
            var speak = false
            app.garage.filterNotNull().collectLatest { state ->
                val trip = state.active ?: run {
                    stopSelf()
                    return@collectLatest
                }
                while (currentCoroutineContext().isActive) {
                    val g = trip.frame(System.currentTimeMillis())
                    if (speak) app.voice.update(trip, g, state.voice)
                    show(trip, g, state.metric)
                    if (g.arrived && speak) break
                    delay(TICK)
                    speak = true
                }
            }
        } finally {
            app.detachGuidance()
        }
    }

    private fun show(trip: Trip, g: Guidance, metric: Boolean) {
        val next = title(g, metric) to detail(trip, g)
        if (next == shown) return
        notifications.notify(ID, notification(trip, g, metric))
    }

    private fun title(g: Guidance, metric: Boolean) =
        if (g.arrived) "Arrived" else "${distance(g.nextMeters, metric)} · ${g.road}"

    private fun detail(trip: Trip, g: Guidance) =
        if (g.arrived) trip.destination.name else "${trip.destination.name} · ${duration(g.secondsLeft)}"

    private fun notification(trip: Trip, g: Guidance, metric: Boolean) =
        notification(title(g, metric), detail(trip, g))

    private fun notification(title: String, detail: String): Notification {
        shown = title to detail
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        val end = PendingIntent.getService(this, 1,
            Intent(this, DriveService::class.java).setAction(END), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_navigation)
            .setContentTitle(title).setContentText(detail)
            .setCategory(Notification.CATEGORY_NAVIGATION)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "End", end).build())
        if (Build.VERSION.SDK_INT >= 31) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return builder.build()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "drive"
        private const val END = "app.comma.action.END_DRIVE"
        private const val ID = 1
        private const val TICK = 1000L

        @Volatile var running = false
            private set

        /** Called when a drive becomes active. A background start the system refuses is not an error. */
        fun start(context: Context) {
            try {
                context.startForegroundService(Intent(context, DriveService::class.java))
            } catch (_: IllegalStateException) {
            }
        }
    }
}
