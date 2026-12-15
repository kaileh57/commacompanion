package app.comma.stage

import androidx.compose.animation.core.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.viewinterop.AndroidView
import app.comma.core.*
import app.comma.ui.*
import kotlinx.coroutines.*
import kotlin.math.*

@Composable
fun VehicleStage(v: VehicleState, flight: NavDropInTransitionState, modifier: Modifier = Modifier) {
    val reduced = LocalReduced.current
    val scope = rememberCoroutineScope()
    val assets = androidx.compose.ui.platform.LocalContext.current.assets
    var ready by remember { mutableStateOf(false) }
    val entry by animateFloatAsState(if (ready || reduced) 1f else 0f, spring(.87f, 215f), label = "Reveal")
    var angle by remember { mutableFloatStateOf(0f) }
    var coast by remember { mutableStateOf<Job?>(null) }
    val wave = remember { Animatable(-4f) }
    val scan = remember { Animatable(-1f) }
    var previous by remember(v.id) { mutableStateOf(v.connection) }
    var shown by remember { mutableStateOf(v) }
    val swap = remember { Animatable(0f) }
    LaunchedEffect(v.id, v.connection, reduced) {
        val reconnect = v.connection == ConnectionState.Local && previous != v.connection
        previous = v.connection
        if (reconnect && !reduced) {
            wave.snapTo(-3.5f)
            wave.animateTo(3.5f, tween(450, easing = LinearEasing))
        }
        wave.snapTo(-4f)
    }
    LaunchedEffect(v.id, v.job?.type, reduced) {
        if (v.job?.type == JobType.Model && !reduced) {
            scan.snapTo(-.24f)
            scan.animateTo(2.12f, tween(3000, easing = LinearEasing))
        }
        scan.snapTo(-1f)
    }
    LaunchedEffect(v.id, reduced) {
        if (shown.id != v.id) {
            coast?.cancel()
            angle = 0f
            val mesh = async(Dispatchers.Default) { VehicleMesh.load(assets, v.body) }
            if (!reduced) swap.animateTo(-1f, tween(145, easing = FastOutLinearInEasing))
            mesh.await()
            shown = v
            swap.snapTo(if (reduced) 0f else 1f)
        }
        // Re-selecting the outgoing vehicle cancels the old effect mid-dissolve.
        if (reduced) swap.snapTo(0f)
        else if (swap.value != 0f) swap.animateTo(0f, spring(.85f, 460f))
    }
    val vehicle = if (shown.id == v.id) v else shown
    val p = colors
    // The camera orbits against the finger, so the side of the car under it follows the drag.
    val drag = rememberDraggableState { angle -= it * .24f }
    val pose = StageFrame(vehicle.body,
        p.bg.toArgb(), p.mesh.toArgb(), p.active.toArgb(),
        flight.yaw - (1f - entry) * 9f + angle * (1 - flight.orbit) + swap.value * 25f,
        flight.pitch, wave.value, scan.value)
    AndroidView(factory = { StageView(it) { ready = true } }, onRelease = { it.release() }, update = { it.present(pose) },
        modifier = modifier.fillMaxSize().semantics { contentDescription = "${vehicle.name} · 3D view" }
            .graphicsLayer {
                alpha = ((1 - abs(swap.value)) * entry).coerceIn(.01f, 1f)
                scaleX = .91f + .09f * entry
                scaleY = scaleX
                translationX = swap.value * size.width * .14f
            }.draggable(drag, Orientation.Horizontal, enabled = flight.progress == 0f,
                onDragStarted = { coast?.cancel() }, onDragStopped = { speed ->
                    coast = scope.launch {
                        if (reduced) { angle = 0f; return@launch }
                        val spin = Animatable(angle)
                        if (abs(speed) > 90f) {
                            withTimeoutOrNull(580L) {
                                spin.animateDecay(-speed * .24f, exponentialDecay(frictionMultiplier = 1.38f)) { angle = value }
                            }
                        }
                        spin.animateTo(round(angle / 360) * 360f, spring(.79f, 58f)) { angle = value }
                        angle = 0f
                    }
                }))
}
