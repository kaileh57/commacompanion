package app.comma.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.*
import app.comma.R
import app.comma.core.*
import app.comma.navigation.DestinationPicker
import app.comma.stage.VehicleStage
import kotlinx.coroutines.delay
import kotlin.math.sin

private const val MINUTE = 60_000L

@Composable
internal fun Home(state: CompanionState, progress: Float, drop: Offset, center: (Offset) -> Unit,
                  picker: DrivePicker, plan: RoutePlan, reveal: Float, dismiss: () -> Unit,
                  select: (String) -> Unit, open: (Panel) -> Unit, page: (Page) -> Unit, start: () -> Unit) {
    val v = state.current
    val reduced = LocalReduced.current
    var fleet by remember { mutableStateOf(false) }
    val flight = NavDropInTransitionState(if (reduced) 0f else progress)
    val scroll = rememberScrollState()
    val hidden = Modifier.graphicsLayer {
        alpha = 1f - flight.lift
        translationY = Space.lg.toPx() * flight.lift
    }
    var drag by remember { mutableFloatStateOf(0f) }
    val pull by animateFloatAsState(if (reduced) 0f else drag, spring(.82f, 720f), label = "Pull")
    val density = LocalDensity.current
    val threshold = with(density) { Space.button.toPx() }
    LaunchedEffect(picker.open, progress > 0f) {
        if (picker.open || progress > 0f) {
            fleet = false
            scroll.scrollTo(0)
        }
    }
    @Composable fun heading(visibility: Float = 1f) {
        // The garage opens over the screen; the car and the controls under the header stay where they are.
        BoxWithConstraints(hidden.graphicsLayer { alpha = visibility }) {
            GarageHeader(v, state.presence(nowMillis(MINUTE)), state.metric, fleet) {
                if (picker.open) dismiss() else fleet = !fleet
            }
            FleetMenu(state, fleet, maxWidth, { fleet = false }, { fleet = false; select(it) }) {
                fleet = false
                open(Panel.Pair)
            }
        }
    }
    @Composable fun vehicle(height: Dp, collapse: Dp = 0.dp) {
        val fit = (height - collapse) / height
        Box(Modifier.fillMaxWidth().height(height - collapse).onGloballyPositioned {
            if (progress == 0f || progress == 1f) {
                center(it.positionInRoot() + Offset(it.size.width * .5f, it.size.height * .5f))
            }
        }) {
            VehicleStage(v, flight, Modifier.requiredHeight(height).graphicsLayer {
                translationX = drop.x * flight.descent
                translationY = drop.y * flight.descent - Space.gutter.toPx() * sin(flight.orbit * Math.PI).toFloat()
                scaleX = flight.scale * (fit + (1f - fit) * flight.descent)
                scaleY = scaleX
                alpha = 1f - flight.puck
            })
            if (picker.open) Box(Modifier.matchParentSize().clickable(
                interactionSource = null, indication = null, onClickLabel = "Dismiss destination", onClick = dismiss))
        }
    }
    @Composable fun primary() {
        Box(hidden.padding(horizontal = Space.gutter)) {
            ActionButton("Start Drive", icon = R.drawable.ic_navigation, enabled = picker.startable(state) || state.driving, onClick = start)
        }
    }
    @Composable fun lower(height: Dp, insets: Dp, gap: Dp, wide: Boolean = false) {
        Box(Modifier.fillMaxWidth().padding(horizontal = insets)) {
            if (reveal < 1f) {
                Column(hidden.graphicsLayer {
                    alpha = 1f - reveal
                    if (!reduced) translationY = Space.gutter.toPx() * reveal
                }.then(if (picker.open) Modifier.clearAndSetSemantics { } else Modifier)
                    .then(if (wide) Modifier.height(height).verticalScroll(rememberScrollState()) else Modifier)) {
                    Menu(v, open, page, gap, wide)
                }
            }
            if (picker.open || reveal > 0f) {
                DestinationPicker(state, picker, plan, hidden.height(height)
                    .offset { IntOffset(0, if (reduced) 0 else (Space.xl.toPx() * (1f - reveal) + pull * .48f).toInt()) }
                    .graphicsLayer { alpha = reveal }, dismiss)
            }
        }
    }

    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val currentIme = with(density) { (WindowInsets.ime.getBottom(density) - bars.getBottom(density)).coerceAtLeast(0).toDp() }
    // The OS closes the keyboard during launch. Hold the measured pose until the car lands.
    var lastIme by remember { mutableStateOf(0.dp) }
    SideEffect { if (progress == 0f && !state.driving) lastIme = currentIme }
    val ime = if (picker.open && state.driving) lastIme else currentIme
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(bars).clipToBounds()
        .draggable(rememberDraggableState { drag = (drag + it).coerceIn(0f, threshold * 3) },
            Orientation.Vertical, enabled = picker.open && progress == 0f,
            onDragStopped = { if (drag > threshold || it > 1300f) dismiss(); drag = 0f }), Alignment.TopCenter) {
        val height = maxHeight
        val space = if (height < 800.dp) Space.lg else Space.gutter
        val insets = if (maxWidth < 370.dp) Space.lg else Space.gutter
        if (maxWidth >= 600.dp && maxWidth > maxHeight) {
            Row(Modifier.widthIn(max = Space.maxWidth * 2).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1.15f).padding(vertical = Space.sm), verticalArrangement = Arrangement.Center) {
                    heading()
                    vehicle((height - Space.row - Space.button - Space.lg)
                        .coerceIn(Space.button, 384.dp))
                    primary()
                }
                Box(Modifier.weight(1f)) { lower(height - Space.sm, Space.lg, Space.sm, true) }
            }
        } else {
            val stageHeight = (height * .30f).coerceIn(maxOf(184.dp, maxWidth * .52f).coerceAtMost(352.dp), 384.dp)
            val gap = space + (Space.lg - space) * reveal
            val rest = height - stageHeight - Space.lg - Space.row - Space.button - Space.lg
            val panel = maxOf(rest, Space.row * 4)
            val input = if (height >= 700.dp) Space.row * 3 + Space.gutter else Space.row * 2 + Space.lg
            val needed = maxOf(panel - rest, ime - rest + input).coerceAtLeast(0.dp) * reveal
            val collapse = needed.coerceAtMost(stageHeight - Space.row)
            val shift = (needed - collapse).coerceAtMost(Space.row * 2)
            Column(Modifier.widthIn(max = Space.maxWidth).fillMaxWidth()
                .verticalScroll(scroll, enabled = !picker.open && progress == 0f)
                .offset(y = -shift).padding(top = Space.lg)) {
                heading((1f - shift / Space.hit).coerceIn(0f, 1f))
                vehicle(stageHeight, collapse)
                primary()
                Spacer(Modifier.height(gap))
                lower(panel, insets, space)
                if (reveal < 1f) Spacer(Modifier.height(Space.gutter))
            }
        }
    }
}

@Composable
private fun Menu(v: VehicleState, open: (Panel) -> Unit, page: (Page) -> Unit, space: Dp, dense: Boolean = false) {
    Shortcuts(v, open, dense)
    AnimatedVisibility(v.job != null || v.upload.enabled, enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut()) {
        ProgressStrip(v) { open(Panel.Firehose) }
    }
    Spacer(Modifier.height(space))
    // A paired comma's Bluetooth link carries no recordings or car access, so those demo pages stay with demo cars.
    val hidden = if (v.ble) setOf(Page.Home, Page.Review, Page.Access, Page.Drives) else setOf(Page.Home, Page.Review)
    for (target in Page.entries.filter { it !in hidden }) {
        Rule()
        Item(target.icon, target.label, compact = dense) { page(target) }
    }
}

@Composable
fun nowMillis(interval: Long = 500L): Long {
    val now by produceState(System.currentTimeMillis(), interval) {
        while (true) { value = System.currentTimeMillis(); delay(interval) }
    }
    return now
}

@Composable
private fun ProgressStrip(v: VehicleState, details: () -> Unit) {
    val now = nowMillis(250)
    val job = v.job
    val progress = job?.progress(now) ?: v.upload.fraction(now)
    val animated by animateFloatAsState(progress, label = "Device progress")
    Column(Modifier.fillMaxWidth().padding(top = Space.lg).then(
        if (job == null) Modifier.clickable(onClick = details) else Modifier)) {
        Label(if (job != null) "${job.type.label} · ${(progress * 100).toInt()}%" else "Firehose · ${v.upload.status(now)}",
            Type.small, colors.muted)
        Spacer(Modifier.height(Space.xs))
        LinearProgressIndicator(progress = { animated }, color = colors.active, trackColor = colors.raised,
            modifier = Modifier.fillMaxWidth().height(Space.xs))
    }
}
