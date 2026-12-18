package app.comma.link

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.comma.CompanionApp
import app.comma.core.*

/**
 * A paired comma for screenshots, in debug builds only. Each broadcast sets one piece of what the car would report:
 *
 *     adb shell am broadcast -n app.comma.companion/app.comma.link.StandIn --es do pair
 *     ... --es do link --es as connected|searching|offline|foreign
 *     ... --es do unreadable [--es as no]
 *     ... --es do pose --ef lat 33.0198 --ef lon -96.7066 --ef bearing 270 --ef speed 12
 *     ... --es do delivery --es as sending|taken|refused|noanswer [--es cause farFromCar]
 *     ... --es do status --es state active [--es reason gpsLost] [--es turns driver] [--es signal wanted] [--es cleared y]
 *         [--es waiting <id>]
 *         [--es lane left] [--es blinker left] [--ei timer 0] [--es alert "…"]
 *     ... --es do driving --es as engaged --ef speed 12
 *     ... --es do reset
 */
class StandIn : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as CompanionApp
        val now = System.currentTimeMillis()
        val route = app.garage.value?.active?.carRoute
        fun text(key: String) = intent.getStringExtra(key)
        CarLink.standIn = true
        when (text("do")) {
            "pair" -> {
                Vehicles.add(app, CommaGrant("x", "x", "ES256", "1a2b3c4d5e6f7a8b", "c4f1e2"))
                CarLink.link.value = Link.Connected("comma 1a2b")
            }
            "car" -> app.edit { state ->
                state.copy(fleet = state.fleet.map {
                    if (it.ble) it.copy(name = text("name") ?: it.name, params = it.params.copy(platform = text("platform") ?: "")) else it
                })
            }
            "link" -> {
                CarLink.link.value = when (text("as")) {
                    "searching" -> Link.Searching("comma 1a2b")
                    "offline" -> Link.Offline("comma 1a2b", "Not in reach")
                    "foreign" -> Link.Offline("comma 1a2b", "This comma is not running TurnPilot", foreign = true)
                    else -> Link.Connected("comma 1a2b")
                }
                // As the real link does on a drop: what the car said is not what it says now.
                if (CarLink.link.value !is Link.Connected) { CarLink.status.value = null; CarLink.driving.value = null }
            }
            "pose" -> CarLink.pose.value = CarPose(intent.getFloatExtra("lat", 0f).toDouble(),
                intent.getFloatExtra("lon", 0f).toDouble(), intent.getFloatExtra("bearing", 0f).toDouble(),
                intent.getFloatExtra("speed", 0f).toDouble(), now)
            "delivery" -> CarLink.delivery.value = (route ?: "none") to when (text("as")) {
                "taken" -> Delivery.Taken("pending")
                "refused" -> Delivery.Refused(text("cause") ?: "farFromCar")
                "noanswer" -> Delivery.NoAnswer
                else -> Delivery.Sending
            }
            "status" -> {
                // As TurnPilot d9359c5ee writes it: running names the driven route, null for one only shown or ended.
                val state = text("state") ?: "active"
                val running = route.takeIf { state in DRIVEN || state == "arrived" && text("cleared") == null }
                CarLink.status.value = if (state == "none") null else NavStatus(v = 1, boot = "stand-in", seq = now,
                    onroad = true,
                    route = NavStatus.RouteStatus(route, state, reason = text("reason"),
                        executable = text("cleared") == null, running = running, waiting = text("waiting"),
                        turns = text("turns") ?: if (running != null && text("reason") == null) "car" else "driver"),
                    progress = if (text("cleared") == null) NavStatus.Progress() else null,
                    next = text("signal")?.let { NavStatus.Next(signal = NavStatus.Signal("right", "Oak St", "Signal right: Oak St", it)) },
                    lane = text("lane")?.let { NavStatus.Lane(need = it, stage = text("stage") ?: "Waiting") },
                    car = NavStatus.CarState("Engaged", text("blinker"), text("blindspot"), intent.getIntExtra("timer", 0)),
                    alert = text("alert")?.let { NavStatus.Alert("skip", it) })
                CarLink.rehearse()
            }
            "unreadable" -> { CarLink.status.value = null; CarLink.unreadable.value = text("as") != "no" }
            "ending" -> if (text("as") == "landed") CarLink.cancelLanded() else android.util.Log.i("StandIn", "cancelling ${CarLink.cancellingIds()} service ${CarLink.cancelling.value}")
            "driving" -> CarLink.driving.value = Triple(text("as") ?: "engaged",
                intent.getFloatExtra("speed", 0f).toDouble(), now)
            "reset" -> {
                CarLink.standIn = false
                CarLink.status.value = null; CarLink.pose.value = null; CarLink.driving.value = null
                CarLink.delivery.value = null
                Vehicles.remove(app)
            }
        }
    }
}

/** The states in which the car drives the route it names. */
private val DRIVEN = setOf("active", "replace_pending", "rerouting", "suspended")
