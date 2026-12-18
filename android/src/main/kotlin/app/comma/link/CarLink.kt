package app.comma.link

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import app.comma.CompanionApp
import app.comma.core.*
import app.comma.navigation.Osm
import app.comma.navigation.Whereabouts
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.*

/** Where the link to the paired comma stands. */
sealed interface Link {
    data object Unpaired : Link
    data object NeedsPermission : Link
    data class Searching(val name: String) : Link
    data class Connected(val name: String) : Link
    /** [foreign]: the comma answered, but it does not run TurnPilot. */
    data class Offline(val name: String, val why: String, val foreign: Boolean = false) : Link
}

/** Pairing with the eight-digit code the comma shows under Connect phone. */
sealed interface Pairing {
    data object Idle : Pairing
    data object Finding : Pairing
    /** The comma shows these six digits beside its Allow button. */
    data class Check(val digits: String) : Pairing
    data class Failed(val why: String) : Pairing
}

/** What became of the route the trip sent, in the trip bar's words. */
sealed interface Delivery {
    data object Idle : Delivery
    data object Sending : Delivery
    data class Taken(val state: String) : Delivery
    data class Refused(val cause: String) : Delivery
    /** The car holds the route until the turn it is making winds down. */
    data object Deferred : Delivery
    /** No status named the route within five seconds of the send. */
    data object NoAnswer : Delivery
}

/**
 * The paired comma, for as long as the app is open or a trip is on: one Bluetooth session that reads the car's
 * navigation status and does what [RouteDuty] says for the trip, plus the cancel when a trip ends.
 */
object CarLink {
    private const val TAG = "CommaLink"
    private const val STATUS = "TurnPilotNavStatus"
    private const val TRIP_POLL_MS = 1_000L
    private const val IDLE_POLL_MS = 5_000L
    private const val CONFIRM_POLL_MS = 500L
    private const val SEND_MS = 30_000L
    private const val RETRY_MIN_MS = 2_000L
    private const val RETRY_MAX_MS = 30_000L
    private const val FRESH_MS = 3_000L
    /**
     * How long an End made away from the comma keeps looking for it to cancel the route there: past the car's own
     * expiry, 30 minutes after its last drive, so it never resumes a route the driver ended.
     */
    private const val CANCEL_HOLD_MS = 35 * 60_000L
    private const val ANSWER_BACKOFF_MS = 3_000L
    private const val ANSWER_BACKOFF_MAX_MS = 60_000L
    /** A server that keeps finding no route for the car's request is asked this many times, then left to the driver. */
    private const val FETCH_TRIES = 3
    /** Each refused answer is spoken on the car, so the phone stops after this many and leaves the retry to the driver. */
    private const val ANSWER_TRIES = 3
    private const val HELD_SAVE_MS = 60_000L
    /** Refusals a fresh route from where the car is now can fix. */
    private val REBUILD = setOf("farFromCar", "startsBehind", "stale", "notParent", "abandoned")

    val link = MutableStateFlow<Link>(Link.Unpaired)
    val status = MutableStateFlow<NavStatus?>(null)
    val pose = MutableStateFlow<CarPose?>(null)
    /** The `driving` topic: sunnypilot's engagement word and the car's speed in m/s, with when it came. */
    val driving = MutableStateFlow<Triple<String, Double, Long>?>(null)
    /** What became of a route, keyed by its id so a trip never reads another route's answer. */
    val delivery = MutableStateFlow<Pair<String, Delivery>?>(null)
    val pairing = MutableStateFlow<Pairing>(Pairing.Idle)
    /** Why the last route for the car could not be found, while it matters. */
    val trouble = MutableStateFlow<String?>(null)
    /** The comma wrote a status this app cannot read: nothing it shows is current. */
    val unreadable = MutableStateFlow(false)

    private lateinit var app: CompanionApp
    internal lateinit var keys: KeystoreKeys
    // One thread for all of it: the poll, the reroute fetch and the cancel share the trip's memory.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default.limitedParallelism(1))
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private val kick = Channel<Unit>(Channel.CONFLATED)
    private val foreground = MutableStateFlow(0)
    private val hasGrant = MutableStateFlow(false)
    private var sendSeq = 0
    /** The last `trip` push said a drive is on; `driving` repeats its last value after one ends. */
    private var tripActive = false
    private val held by lazy { app.getSharedPreferences("turnpilot-link", 0) }

    private var memoryFor = 0L
    /** The trip's memory, saved on every change so a restarted app neither resends nor loses an answer. */
    private var memory = RouteDuty.Memory()
        set(value) {
            if (value == field) return
            field = value
            if (memoryFor != 0L) held.edit().putString("memory", json.encodeToString(RouteDuty.Memory.serializer(), value)).apply()
        }
    /** The routes of the trip's reroute answers by id, so the trip follows whichever the car takes. */
    private var answers = mapOf<String, Route>()
        set(value) {
            field = value
            if (memoryFor != 0L) held.edit().putString("answers", json.encodeToString(answersSerializer, value)).apply()
        }
    private val json = Json { ignoreUnknownKeys = true }
    private val answersSerializer = kotlinx.serialization.builtins.MapSerializer(
        kotlinx.serialization.serializer<String>(), Route.serializer())
    private class Awaiting(val id: String, val before: NavStatus?, val at: Long) { var deferred = false }
    private var awaiting: Awaiting? = null
    private var fetch: Job? = null
    private var answerAfter = 0L
    /** When a route last went to the car, so an End's repeated cancel does not overtake it. */
    @Volatile private var sentAt = 0L
    /** Own answers whose routing server was out of reach, in a row: each waits longer, none counts as an answer. */
    private var ownFails = 0
    private var ownKey: Pair<Long, Long>? = null
    private var answerTries = 0
    private var fetchFails = 0
    /** The phone stopped answering the car's request; the driver's Retry starts again. */
    private var spent = false
    private var lastHeld: String? = null
    private var rebuild = false

    /** A trip ended on the phone: cancel whichever of its routes the car still holds, re-checked each read. */
    @Serializable
    private class Ending(val trip: String, val first: String, val ids: Set<String>, val endedAt: Long) {
        @Transient var to: String? = null
        @Transient var at = 0L
    }
    /** Kept apart from the trip's memory, which a new trip clears, so a cancel outlives an app restart. */
    private val endingStore by lazy { app.getSharedPreferences("turnpilot-ending", 0) }
    /** The route last sent while the phone had no trip: to a destination the car had from elsewhere, or a reroute. */
    private var destinationAnswered: CarDuty.Answered? = null
    /** Those routes, by id, with where they go: no trip answers their reroutes, so the link does. */
    private val adopted = mutableMapOf<String, TurnPilot.Destination>()
    /** The car drives such a route, or asks for a route to a destination: the link stays up while it can. */
    private val carAsks = MutableStateFlow(false)
    private val ending = MutableStateFlow<Ending?>(null)
    private var endingHold: Job? = null
    /** An ended trip still has a cancel to deliver: the drive service keeps the phone awake for it. */
    val cancelling = MutableStateFlow(false)

    /** Set only by the debug build's stand-in comma: the link then leaves the reported state alone. */
    @Volatile internal var standIn = false

    val paired get() = ::keys.isInitialized && keys.grant != null
    val onroad get() = driving.value?.let { tripActive && System.currentTimeMillis() - it.third < FRESH_MS } == true ||
        status.value?.onroad == true

    fun attach(app: CompanionApp) {
        this.app = app
        keys = KeystoreKeys(app)
        hasGrant.value = keys.grant != null
        val trip = app.garage.map { it?.active?.carRoute }.distinctUntilChanged()
        scope.launch { trip.collect { wake.trySend(Unit); kick.trySend(Unit) } }
        scope.launch { link.collect { if (keys.grant != null || standIn) Vehicles.reach(app, it) } }
        // An End the comma never heard before the app closed is still owed. Read before the store follows `ending`.
        val owed = endingStore.getString("ending", null)?.let { runCatching { json.decodeFromString(Ending.serializer(), it) }.getOrNull() }
            ?.takeIf { System.currentTimeMillis() - it.endedAt < CANCEL_HOLD_MS }
        scope.launch {
            ending.collect { e ->
                if (e == null) cancelling.value = false
                endingStore.edit().apply {
                    if (e == null) remove("ending") else putString("ending", json.encodeToString(Ending.serializer(), e))
                }.apply()
            }
        }
        owed?.let(::hold)
        loadAdopted()
        scope.launch {
            // A failed pairing leaves the paired comma's link alone; only a pairing under way holds the radio.
            val needed = ending.combine(carAsks) { e, a -> e != null || a }
            combine(foreground, trip, pairing, needed, hasGrant) { f, t, p, o, g ->
                g && (f > 0 || t != null || o) && (p == Pairing.Idle || p is Pairing.Failed)
            }.distinctUntilChanged().collectLatest { wanted ->
                if (standIn) return@collectLatest
                if (wanted) stayLinked() else link.value = idle()
            }
        }
    }

    private var pairJob: Job? = null

    /** Pairs with the comma showing [code]; on success the garage gains it and the link opens. */
    fun pair(code: String) {
        if (pairing.value is Pairing.Finding || pairing.value is Pairing.Check) return
        pairing.value = Pairing.Finding
        pairJob = scope.launch {
            var gatt: Gatt? = null
            try {
                gatt = Gatt.connect(app, null, Wire.newLinkId())
                val (_, grant) = Handshake.pair(gatt.wire, code, keys, Build.MODEL) { pairing.value = Pairing.Check(it) }
                keys.grant = grant
                keys.address = gatt.device.address
                Vehicles.add(app, grant)
                hasGrant.value = true
                pairing.value = Pairing.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.i(TAG, "pairing: ${e.message}")
                pairing.value = Pairing.Failed(e.message ?: "Pairing failed")
            } finally {
                gatt?.close()
            }
        }
    }

    fun stopPairing() {
        pairJob?.cancel()
        pairing.value = Pairing.Idle
    }

    fun started() { foreground.value++; kick.trySend(Unit) }
    fun stopped() { foreground.value-- }

    private fun idle() = keys.grant?.let { Link.Offline(it.name, "") } ?: Link.Unpaired

    /** Android 12 and later ask for Nearby devices; Android 10 and 11 scan only with precise location. */
    fun allowed() = (if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION)).all { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    /**
     * Try again now: reconnect at once, and send the trip's route again. A route the car refused for where it
     * starts is first routed again from where the car is.
     */
    fun retry() {
        scope.launch {
            val d = delivery.value?.second
            if (d is Delivery.Refused && d.cause in REBUILD) rebuild = true
            memory = memory.copy(refused = false, sentHere = false, answered = emptySet(), heldAt = 0,
                forced = memory.forced || d is Delivery.Refused && d.cause == YIELD)
            answerTries = 0; answerAfter = 0; fetchFails = 0; ownFails = 0; spent = false; trouble.value = null
            delivery.value = null
            kick.trySend(Unit); wake.trySend(Unit)
        }
    }

    /** The trip ended on the phone: the car hears a cancel for its route at once, or as soon as it is in reach. */
    fun end(trip: Trip) {
        val first = trip.carRoute ?: return
        // Set before the trip leaves the screen, so the drive service stays up for the cancel.
        cancelling.value = true
        scope.launch {
            // An earlier End still under way keeps its routes: a new End must not drop them uncancelled.
            val ids = (if (memoryFor == trip.started) memory.sent + listOfNotNull(memory.pending) else emptySet()) + first +
                ending.value?.ids.orEmpty()
            fetch?.cancel(); awaiting = null; forgetTrip()
            hold(Ending(trip.started.toString(), first, ids, System.currentTimeMillis()))
            wake.trySend(Unit); kick.trySend(Unit)
        }
    }

    private fun hold(e: Ending) {
        cancelling.value = true
        ending.value = e
        endingHold?.cancel()
        endingHold = scope.launch { delay(CANCEL_HOLD_MS - (System.currentTimeMillis() - e.endedAt)); ending.compareAndSet(e, null) }
    }

    /**
     * Debug builds only: runs the steps that need no session (finish, adopt, hold, dropped) against the status the
     * stand-in comma wrote, as the link loop would.
     */
    internal fun rehearse() = scope.launch {
        val trip = app.garage.value?.active?.takeIf { it.carRoute != null } ?: return@launch
        status.value?.held?.let { lastHeld = it }
        tend(null, trip, status.value, this)
    }

    /** Debug builds only: the route ids an ended trip still cancels, or null when none is pending. */
    internal fun cancellingIds(): Set<String>? = ending.value?.ids

    /** Debug builds only: the car confirmed the cancel, as a real comma's status would show. */
    internal fun cancelLanded() { ending.value = null; endingHold?.cancel() }

    /** Drops the comma from the phone and closes the link; the comma keeps its own list until the driver removes it. */
    fun forget() {
        // A comma forgotten can no longer be told to cancel, and owns no routes.
        endingHold?.cancel(); ending.value = null
        scope.launch { adopted.clear(); saveAdopted() }
        keys.grant = null
        hasGrant.value = false
        status.value = null; driving.value = null
        link.value = Link.Unpaired
        Vehicles.remove(app)
    }

    private suspend fun stayLinked() {
        var backoff = RETRY_MIN_MS
        // The stored address may change when the comma restarts, so a failed try at it scans next time.
        var scan = false
        while (true) {
            val grant = keys.grant ?: run { link.value = Link.Unpaired; return }
            if (!allowed()) { link.value = Link.NeedsPermission; kick.receive(); continue }
            link.value = Link.Searching(grant.name)
            var gatt: Gatt? = null
            var halt: String? = null
            try {
                // Android 10 and 11 cannot scan from the background without background location.
                val mayScan = Build.VERSION.SDK_INT >= 31 || foreground.value > 0
                val known = keys.address.takeUnless { scan && mayScan }?.let { Gatt.adapter(app)?.getRemoteDevice(it) }
                gatt = Gatt.connect(app, known, Wire.newLinkId())
                val session = Handshake.resume(gatt.wire, keys, grant)
                keys.address = gatt.device.address
                link.value = Link.Connected(grant.name)
                backoff = RETRY_MIN_MS
                scan = false
                coroutineScope {
                    val run = async { runCatching { session.run() } }
                    halt = hello(session)
                    if (halt == null) {
                        val jobs = listOf(launch { telemetry(session) }, launch { drive(session) })
                        run.await()
                        jobs.forEach { it.cancel() }
                    } else run.cancel()
                }
                link.value = Link.Offline(grant.name, halt ?: "Disconnected", foreign = halt != null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: CommaRefused) {
                // Every comma advertises the same service, so "unknown phone" may come from a neighbour's comma.
                // The phone keeps its pairing; the driver forgets it by hand if their own comma dropped it.
                link.value = Link.Offline(grant.name, e.message.orEmpty())
                scan = !scan
            } catch (e: Exception) {
                Log.i(TAG, "link: ${e.message}")
                link.value = Link.Offline(grant.name, e.message.orEmpty())
                scan = !scan
            } finally {
                gatt?.close()
                // What the car said is not what it says now.
                status.value = null; driving.value = null; tripActive = false
            }
            // A comma without TurnPilot does not change by trying again; the driver's retry does.
            if (halt != null) kick.receive() else withTimeoutOrNull(backoff) { kick.receive() }
            backoff = (backoff * 2).coerceAtMost(RETRY_MAX_MS)
        }
    }

    /** The first record of every connection. A comma that does not know the key is not running TurnPilot. */
    private suspend fun hello(s: Session): String? = try {
        set(s, buildJsonObject { put("TurnPilotPhone", TurnPilot.hello(++sendSeq, System.currentTimeMillis())) })
        null
    } catch (e: RpcError) {
        if ("unknown param" in e.message.orEmpty()) "This comma is not running TurnPilot" else throw e
    }

    private suspend fun telemetry(s: Session) = coroutineScope {
        launch {
            s.telemetry.collect { env ->
                val d = env["d"] as? JsonObject ?: return@collect
                val now = System.currentTimeMillis()
                when ((env["t"] as? JsonPrimitive)?.contentOrNull) {
                    "trip" -> {
                        tripActive = d.text("state") == "active"
                        if (!tripActive) driving.value = null
                        (d["pose"] as? JsonObject)?.let { p ->
                            val lat = p.num("lat") ?: return@let
                            val lon = p.num("lng") ?: return@let
                            val speed = p.num("v_ego") ?: 0.0
                            pose.value = CarDuty.pose(pose.value, lat, lon, p.num("bearing"), speed, now)
                        }
                    }
                    "driving" -> if (tripActive) driving.value = Triple(d.text("status") ?: "disengaged", d.num("v_ego") ?: 0.0, now)
                }
            }
        }
        try {
            s.call("telemetry.subscribe", buildJsonObject {
                putJsonObject("topics") { putJsonObject("trip") { put("hz", 1) }; putJsonObject("driving") { put("hz", 1) } }
            })
        } catch (e: RpcError) {
            Log.i(TAG, "no telemetry: ${e.message}")
        }
    }

    private suspend fun read(s: Session): NavStatus? {
        val values = s.call("params.get", buildJsonObject { putJsonArray("keys") { add(STATUS) } }).jsonObject["values"]
        val raw = (values as? JsonObject)?.get(STATUS)?.takeIf { it is JsonObject } ?: return status.value.also { unreadable.value = false }
        val read = NavStatus.parse(raw)
        // A status this app cannot read clears the old one, so nothing stale passes for live.
        unreadable.value = read == null
        status.value = read
        read?.let { Vehicles.named(app, it) }
        return read
    }

    private suspend fun set(s: Session, values: JsonObject) =
        s.call("params.set", buildJsonObject { put("values", values) }, SEND_MS)

    private suspend fun drive(s: Session) = coroutineScope {
        Vehicles.learn(app, s)
        memory = memory.copy(sentHere = false)
        // However the link ends, the car's ask no longer holds it: the driver's own trip or the app in front does.
        coroutineContext.job.invokeOnCompletion { carAsks.value = false }
        while (true) {
            ending.value?.let { if (it.to == null) cancel(s, it, status.value?.held?.takeIf { h -> h in it.ids } ?: it.first) }
            val now = read(s)
            now?.held?.let { lastHeld = it }
            ending.value?.let { follow(s, it, now) }
            val trip = app.garage.value?.active?.takeIf { it.carRoute != null }
            if (trip != null) tend(s, trip, now, this)
            else if (ending.value == null) answerOwn(s, now, this)
            carAsks.value = trip == null && ending.value == null &&
                (now?.held in adopted || CarDuty.destination(now, null, System.currentTimeMillis()) != null)
            val fast = awaiting != null || memory.pending != null
            // In front, the garage shows the car as it is, the parked blinker included.
            val busy = trip != null || ending.value != null || foreground.value > 0 || carAsks.value
            withTimeoutOrNull(if (fast) CONFIRM_POLL_MS else if (busy) TRIP_POLL_MS else IDLE_POLL_MS) { wake.receive() }
        }
    }

    private suspend fun cancel(s: Session, e: Ending, id: String) {
        val doc = TurnPilot.cancel(id)
        Trips.log(app, e.trip, "cancel", doc)
        set(s, buildJsonObject { put("TurnPilotRoute", doc) })
        e.to = id; e.at = System.currentTimeMillis()
    }

    /** Cancels again while the car still holds or keeps waiting any route of the ended trip. */
    private suspend fun follow(s: Session, e: Ending, now: NavStatus?) {
        when (val step = CarDuty.end(now, e.ids, e.to, e.at, System.currentTimeMillis(), sentAt)) {
            is CarDuty.End.Cancel -> cancel(s, e, step.id)
            CarDuty.End.Done -> if (ending.compareAndSet(e, null)) endingHold?.cancel()
            CarDuty.End.Wait -> Unit
        }
    }

    private suspend fun tend(s: Session?, trip: Trip, now: NavStatus?, scope: CoroutineScope) {
        val id = trip.carRoute ?: return
        val at = System.currentTimeMillis()
        if (memoryFor != trip.started) recall(trip, id)
        if (now?.held == id && (at - memory.heldAt > HELD_SAVE_MS || memory.heldBoot != now.boot)) {
            memory = memory.copy(heldAt = at, heldBoot = now.boot)
        }
        // Seen once, an arrival holds: if the link drops before the car lets the route go, it is not sent again.
        if (now?.route?.state == "arrived" && now.route.id == id && !memory.arrived) memory = memory.copy(arrived = true)
        awaiting?.let { confirm(it, now, at) }
        if (rebuild) { rebuild = false; routeAgain(scope, trip); return }
        val end = trip.destination.lat?.let { lat -> trip.destination.lon?.let { Point.at(lat, it) } }
        val near = pose.value?.let { p -> end?.distance(p.point) }?.let { it < RouteDuty.NEAR_END_M } == true
        when (val step = RouteDuty.step(id, now, memory, at, lastHeld, near)) {
            is RouteDuty.Step.Finish -> finish(trip, step.words)
            is RouteDuty.Step.Adopt -> adopt(trip, step.id)
            is RouteDuty.Step.AnswerRefused -> refusedAnswer(id, step.cause, at)
            RouteDuty.Step.Answer -> if (s != null && !spent) answer(scope, s, trip, now, at)
            RouteDuty.Step.Send -> if (s != null && awaiting == null && fetch?.isActive != true) {
                send(s, trip, Trips.document(trip, ++sendSeq, parent = parent(now, id)), id, now)
            }
            RouteDuty.Step.Dropped -> mark(id, Delivery.Refused("dropped"))
            RouteDuty.Step.Yield -> mark(id, Delivery.Refused(YIELD))
            RouteDuty.Step.Hold -> if (awaiting?.id != id) {
                // A request the phone gave up on stays a refusal, with its Retry, until the car drives on.
                val stuck = spent && now?.route?.state in setOf("suspended", "rerouting")
                val taken = Delivery.Taken(now?.route?.state ?: "active")
                if (!stuck && delivery.value != (id to taken)) { spent = false; mark(id, taken) }
            }
            RouteDuty.Step.Wait -> Unit
        }
    }

    /** Takes up a trip: its saved memory and answers if the app restarted during it, or a fresh start. */
    private fun recall(trip: Trip, id: String) {
        val mine = held.getLong("trip", 0) == trip.started
        if (!mine) held.edit().clear().putLong("trip", trip.started).apply()
        memoryFor = trip.started
        memory = held.getString("memory", null)?.takeIf { mine }
            ?.let { runCatching { json.decodeFromString(RouteDuty.Memory.serializer(), it) }.getOrNull() }
            ?.let { it.copy(sent = it.sent + id, sentHere = false) } ?: RouteDuty.Memory(sent = setOf(id))
        answers = held.getString("answers", null)?.takeIf { mine }
            ?.let { runCatching { json.decodeFromString(answersSerializer, it) }.getOrNull() } ?: emptyMap()
        awaiting = null; answerTries = 0; answerAfter = 0; fetchFails = 0; spent = false; rebuild = false; ownFails = 0
        trouble.value = null
    }

    private fun forgetTrip() {
        memoryFor = 0
        held.edit().clear().apply()
    }

    /** The parent a new document names: the route the car drives, also while it shows a refusal of another. */
    private fun parent(now: NavStatus?, id: String) =
        (now?.parent ?: lastHeld?.takeIf { now?.route?.state == "rejected" && now.route.turns == null })?.takeIf { it != id }

    private fun confirm(a: Awaiting, now: NavStatus?, at: Long) {
        when (val r = Receipt.of(a.id, a.before, now)) {
            is Receipt.Taken -> { awaiting = null; mark(a.id, Delivery.Taken(r.state)) }
            is Receipt.Refused -> { awaiting = null; memory = memory.copy(refused = true); mark(a.id, Delivery.Refused(r.cause)) }
            Receipt.Deferred -> { a.deferred = true; mark(a.id, Delivery.Deferred) }
            Receipt.Waiting -> if (at - a.at > if (a.deferred) RouteDuty.ANSWER_MS else Receipt.CONFIRM_MS) {
                awaiting = null; mark(a.id, Delivery.NoAnswer)
            }
        }
    }

    /** The car finished or ended the route itself: the trip ends here too, and the route is never sent again. */
    private fun finish(trip: Trip, words: String?) {
        val traveled = CarRide.traveled(trip)
        app.edit { if (it.active?.started == trip.started) it.finish(System.currentTimeMillis(), traveled) else it }
        forgetTrip(); awaiting = null; fetch?.cancel()
        words?.let(app::message)
    }

    /** The car drives answer [id]: the trip takes its route, or keeps its line if the app lost that answer's route. */
    private fun adopt(trip: Trip, id: String) {
        val route = answers[id] ?: trip.route
        if (route != null) app.edit { it.reroute(id, route, trip.carRoute!!) }
        val key = memory.pendingKey.takeIf { memory.pending == id }
        memory = memory.copy(pending = memory.pending.takeIf { it != id }, answered = memory.answered + listOfNotNull(key),
            sent = memory.sent + id, heldAt = System.currentTimeMillis())
        answers = answers - id; answerTries = 0; fetchFails = 0; spent = false
        trouble.value = null
        mark(id, Delivery.Taken("active"))
    }

    private fun refusedAnswer(id: String, cause: String, at: Long) {
        val key = memory.pendingKey
        memory = memory.copy(pending = null)
        answerTries++
        answerAfter = at + ANSWER_BACKOFF_MS * answerTries
        if (answerTries >= ANSWER_TRIES) giveUp(id, key, NO_NEW_ROUTE)
    }

    /** The phone stops answering the car's open request and shows why, with Retry. */
    private fun giveUp(id: String, key: Pair<Long, Long>?, cause: String) {
        spent = true
        memory = memory.copy(answered = memory.answered + listOfNotNull(key))
        mark(id, Delivery.Refused(cause))
    }

    /** The car's own position when it is fresh: a reroute starts from where the car is, not where it asked. */
    private fun freshPose() = pose.value?.takeIf { System.currentTimeMillis() - it.atMs < FRESH_MS }

    /** A lookup of the phone's own fix under way, so a wait for a position asks one at a time. */
    private var finding: Job? = null

    /** The phone's own fix, fresh and close enough to route the car from, when the car has none. */
    private fun phonePose(): CarPose? {
        val fix = Whereabouts.precise() ?: return null
        val moving = onroad || (pose.value?.speed ?: 0.0) > CarDuty.MOVING_MPS
        if (!CarDuty.phoneFix(System.currentTimeMillis() - Whereabouts.fixedAt, moving)) return null
        return CarPose(fix.lat, fix.lon, null, 0.0, Whereabouts.fixedAt)
    }

    /** No position to route from: the car asked without a fix and has none now. Waits, and asks the phone too. */
    private fun noPosition(scope: CoroutineScope, at: Long) {
        trouble.value = WAITING_FOR_POSITION
        answerAfter = at + ANSWER_BACKOFF_MS
        // Android gives an app no location while it is not in front, and this one asks for none in the background.
        // A moving car takes only a fix seconds old, so the look asks for one that new.
        val age = if (onroad) CarDuty.MOVING_FIX_MS else Whereabouts.PRECISE_MS
        if (foreground.value > 0 && finding?.isActive != true) finding = scope.launch { Whereabouts.find(app, age) }
    }

    /** Routes the car's open request off the poll, so status reads and a cancel never wait on the server. */
    private fun answer(scope: CoroutineScope, s: Session, trip: Trip, now: NavStatus?, at: Long) {
        if (fetch?.isActive == true || at < answerAfter) return
        val asked = RouteAsk.of(now)?.pose != null
        val fresh = freshPose() ?: if (asked) null else phonePose()
        if (fresh == null && !asked) return noPosition(scope, at)
        fetch = scope.launch {
            val found = Trips.answer(trip, now, fresh) { ++sendSeq }
            if (found == null) {
                val why = Osm.failure ?: NO_ROUTE
                trouble.value = why
                fetchFails++
                // A server that answers "no route" means it; one out of reach is asked again, less and less often.
                if (why == NO_ROUTE && fetchFails >= FETCH_TRIES) giveUp(trip.carRoute!!, RouteAsk.of(now)?.key, NO_ROUTE)
                answerAfter = System.currentTimeMillis() +
                    minOf(ANSWER_BACKOFF_MS shl (fetchFails - 1).coerceAtMost(5), ANSWER_BACKOFF_MAX_MS)
                return@launch
            }
            if (!still(trip)) return@launch
            fetchFails = 0
            answers = answers + (found.id to found.route)
            memory = memory.copy(pending = found.id, pendingKey = found.key, pendingAt = System.currentTimeMillis(),
                sent = memory.sent + found.id)
            trouble.value = null
            if (!write(s, trip, found.doc, found.id)) refusedAnswer(trip.carRoute!!, "size", System.currentTimeMillis())
        }
    }

    /** A new route from where the car is now, under a new id, for a trip the car refused for where it started. */
    private fun routeAgain(scope: CoroutineScope, trip: Trip) {
        if (fetch?.isActive == true) return
        fetch = scope.launch {
            val p = freshPose() ?: pose.value
            val from = p?.let { TurnPilot.Origin(it.lat, it.lon, TurnPilot.heading(it.bearing, it.speed)) }
            val found = from?.let { Osm.route(trip.destination, it, fresh = true) }
            if (found == null) { trouble.value = if (from == null) WAITING_FOR_POSITION else Osm.failure; return@launch }
            if (!still(trip)) return@launch
            val id = TurnPilot.newId(System.currentTimeMillis())
            app.edit { it.reroute(id, found.route, trip.carRoute!!) }
            memory = memory.copy(sent = memory.sent + id, refused = false, sentHere = false, heldAt = 0)
            trouble.value = null
            wake.trySend(Unit)
        }
    }

    /**
     * A destination the car has from elsewhere, comma connect's or another phone's, while this phone has no trip: the
     * car asks for a route to it (`request.kind` route), and the phone routes there. The link then owns that route,
     * so it answers its reroutes too, to the same destination, until the car drives none of them.
     */
    private fun answerOwn(s: Session, now: NavStatus?, scope: CoroutineScope) {
        val at = System.currentTimeMillis()
        keepAdopted(now)
        val ask = CarDuty.destination(now, destinationAnswered, at)
            ?: CarDuty.reroute(now, adopted.keys, destinationAnswered, at) ?: return
        val to = ask.destination?.let { TurnPilot.Destination(it.lat, it.lon, it.name) } ?: adopted[now?.held] ?: return
        // A new request starts clean: an outage while answering the last one does not hold it back.
        if (ask.key != ownKey) {
            ownKey = ask.key
            if (ownFails > 0) { ownFails = 0; answerAfter = 0 }
        }
        if (fetch?.isActive == true || at < answerAfter) return
        // The car's position now beats the one it asked from, which a refusal would only repeat.
        val p = freshPose() ?: ask.pose?.let { CarPose(it.lat, it.lon, it.bearing, it.speed ?: 0.0, at) } ?: phonePose()
            ?: return noPosition(scope, at)
        // Each answer to the same request, which the car refused or never showed, waits longer before the next.
        val tries = destinationAnswered?.takeIf { it.key == ask.key }?.tries ?: 0
        answerAfter = at + minOf(ANSWER_BACKOFF_MS shl tries.coerceAtMost(5), ANSWER_BACKOFF_MAX_MS)
        fetch = scope.launch {
            val from = TurnPilot.Origin(p.lat, p.lon, TurnPilot.heading(p.bearing, p.speed))
            val avoid = ask.avoid?.takeIf { it.lat != 0.0 || it.lon != 0.0 }?.let { listOf(it.lat to it.lon) }.orEmpty()
            val found = Osm.route(Place(to.name.ifBlank { "Destination" }, "", lat = to.lat, lon = to.lon), from, avoid, fresh = true)
            // The routing took a while: a trip or End begun meanwhile, or a new request, owns the car now.
            val t = System.currentTimeMillis()
            val still = status.value?.let {
                CarDuty.destination(it, destinationAnswered, t) ?: CarDuty.reroute(it, adopted.keys, destinationAnswered, t)
            }
            if (app.garage.value?.active?.carRoute != null || ending.value != null || still?.key != ask.key) return@launch
            val id = TurnPilot.newId(t)
            val why = if (found == null) Osm.failure ?: NO_ROUTE else null
            if (why != null && why != NO_ROUTE) {
                // Never reached the car, so it counts as no answer: asked again soon, as the trip path does.
                Log.i(TAG, "own answer: $why")
                ownFails++
                answerAfter = t + minOf(ANSWER_BACKOFF_MS shl (ownFails - 1).coerceAtMost(5), ANSWER_BACKOFF_MAX_MS)
                return@launch
            }
            ownFails = 0
            // A route sent, or a server sure there is none: either answers this request, and the next try waits.
            destinationAnswered = CarDuty.Answered(id, ask.key, t, tries + 1)
            if (found == null) { Log.i(TAG, "own answer: no route"); return@launch }
            val doc = TurnPilot.route(id, ++sendSeq, t, from, to, found.steps, answers = ask.seq, parent = now?.parent)
            val sent = try { RouteDocs.forCar(doc) } catch (e: TooLarge) { Log.i(TAG, "own answer: too large"); return@launch }
            Trips.log(app, "destination", ask.kind, sent)
            sentAt = System.currentTimeMillis()
            adopted[id] = to
            saveAdopted()
            try {
                set(s, buildJsonObject {
                    put("TurnPilotRoute", sent)
                    put("NavigationEnabled", true)
                    put("TurnPilotPhone", TurnPilot.hello(++sendSeq, System.currentTimeMillis()))
                })
            } catch (e: RpcError) {
                Log.i(TAG, "own answer: ${e.message}")
            }
        }
    }

    /** Forgets the routes the link owns once the car drives, holds and asks for none of them. */
    private fun keepAdopted(now: NavStatus?) {
        if (now == null || adopted.isEmpty()) return
        val asking = now.held == null && RouteAsk.of(now)?.kind == "route"
        if (now.held in adopted || now.route.waiting in adopted || now.route.id in adopted || asking) return
        adopted.clear()
        saveAdopted()
    }

    private fun saveAdopted() {
        val all = buildJsonObject { adopted.forEach { (id, to) -> put(id, to.json()) } }
        endingStore.edit().putString("adopted", all.toString()).apply()
    }

    private fun loadAdopted() = runCatching {
        json.parseToJsonElement(endingStore.getString("adopted", null) ?: return@runCatching).jsonObject.forEach { (id, v) ->
            val o = v.jsonObject
            adopted[id] = TurnPilot.Destination(o["lat"]!!.jsonPrimitive.double, o["lon"]!!.jsonPrimitive.double,
                o["name"]?.jsonPrimitive?.contentOrNull.orEmpty())
        }
    }

    private fun still(trip: Trip) = ending.value == null &&
        app.garage.value?.active?.let { it.started == trip.started && it.carRoute == trip.carRoute } == true

    /** Writes a route document; false when it is too long for the car. A refused write shows as a refusal. */
    private suspend fun write(s: Session, trip: Trip, doc: JsonObject, id: String): Boolean {
        val sent = try {
            RouteDocs.forCar(doc)
        } catch (e: TooLarge) {
            return false
        }
        Trips.log(app, trip.started.toString(), "route", sent)
        sentAt = System.currentTimeMillis()
        try {
            set(s, buildJsonObject {
                put("TurnPilotRoute", sent)
                put("NavigationEnabled", true)
                put("TurnPilotPhone", TurnPilot.hello(++sendSeq, System.currentTimeMillis()))
            })
        } catch (e: RpcError) {
            memory = memory.copy(refused = true)
            mark(id, Delivery.Refused(e.message ?: "unknown"))
        }
        return true
    }

    private suspend fun send(s: Session, trip: Trip, doc: JsonObject, id: String, before: NavStatus?) {
        memory = memory.copy(sentHere = true, sent = memory.sent + id)
        mark(id, Delivery.Sending)
        if (!write(s, trip, doc, id)) {
            memory = memory.copy(refused = true)
            mark(id, Delivery.Refused("size"))
            return
        }
        if (delivery.value?.second is Delivery.Sending) awaiting = Awaiting(id, before, System.currentTimeMillis())
    }

    private fun mark(id: String, d: Delivery) { delivery.value = id to d }

    /** Refusal causes of the phone's own, beside the car's. */
    const val YIELD = "commaDestination"
    const val NO_NEW_ROUTE = "noNewRoute"
    const val NO_ROUTE = "No route found"
    const val WAITING_FOR_POSITION = "Waiting for the car’s position"

    private fun JsonObject.num(key: String) = (this[key] as? JsonPrimitive)?.doubleOrNull
    private fun JsonObject.text(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
}
