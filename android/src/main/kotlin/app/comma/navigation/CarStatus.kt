package app.comma.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.scale
import app.comma.R
import app.comma.core.*
import app.comma.ui.*

private const val FADE_MS = 150

@Composable
private fun Tone.color() = when (this) {
    Tone.Plain -> colors.text
    Tone.Active -> colors.active
    Tone.Warn -> colors.warn
}

/** A readout, with no engage or disengage action on the phone. */
@Composable
internal fun PilotLabel(car: CarLive, text: String = if (car.engaged) car.pilot.label else Pilot.Ready.label,
                        style: TextStyle = Type.action) {
    val tint by animateColorAsState(when (car.pilot) {
        Pilot.Engaged -> colors.active
        Pilot.Overriding -> colors.warn
        else -> colors.muted
    }, tween(FADE_MS), label = "Pilot")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
        if (car.onroad) Glyph(R.drawable.ic_steering_wheel, tint, Space.lg)
        AnimatedContent(text, transitionSpec = {
            (fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS)))
                .using(SizeTransform(clip = false) { _, _ -> tween(FADE_MS) })
        }, label = "Pilot state") { Label(it, style, tint) }
    }
}

@Composable
internal fun GarageStatus(car: CarLive, metric: Boolean, compact: Boolean) {
    val style = if (compact) Type.small else Type.label
    Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        PilotLabel(car, car.status, if (car.onroad || compact) style else Type.detail)
        if (car.onroad) {
            Label("·", style, colors.muted)
            Label(speed(car.mph, metric), style)
        }
        // The car reads the stalk parked too, so the driver can see the comma hears it.
        car.blinker?.let { side ->
            Label("·", style, colors.muted)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                Box(if (side == Side.Right) Modifier.scale(-1f, 1f) else Modifier) { Glyph(R.drawable.ic_arrow_left, colors.active, Space.lg) }
                Label(if (side == Side.Left) "Left signal" else "Right signal", style, colors.active)
            }
        }
    }
}

@Composable
internal fun RideStatus(car: CarLive, metric: Boolean, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.semantics(mergeDescendants = true) {}) {
        val stack = maxWidth / LocalDensity.current.fontScale < 232.dp
        val reading = speed(car.mph, metric)
        val surface = Modifier.background(colors.bg, RoundedCornerShape(Space.gutter))
            .padding(horizontal = Space.lg, vertical = Space.sm)
        if (stack) {
            Column(surface) {
                Label(reading, Type.action)
                PilotLabel(car, style = Type.small)
            }
        } else Row(surface.heightIn(min = Space.xl), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.md)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                Label(reading.substringBefore(' '), Modifier.alignByBaseline(), Type.title)
                Label(reading.substringAfter(' '), Modifier.alignByBaseline(), Type.small, colors.muted)
            }
            Box(Modifier.width(1.dp).height(Space.gutter - Space.xs).background(colors.pressed))
            PilotLabel(car, style = Type.label)
        }
    }
}

/** The lane instruction shares the maneuver surface and never floats over the route. */
@Composable
internal fun LaneBanner(prompt: LanePrompt?) {
    val reduced = LocalReduced.current
    AnimatedContent(prompt, transitionSpec = {
        (fadeIn(tween(FADE_MS)) togetherWith fadeOut(tween(FADE_MS))).using(
            SizeTransform { _, _ -> tween(if (reduced) 0 else FADE_MS) })
    }, contentAlignment = Alignment.TopStart, label = "Lane instruction") { stage ->
        if (stage != null) Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter)) {
            Rule()
            val color = stage.tone.color()
            Row(Modifier.fillMaxWidth().heightIn(min = Space.hit)
                .semantics(mergeDescendants = true) {
                    contentDescription = if (stage.text.endsWith(stage.side.word)) stage.text
                        else "${stage.text}, ${stage.side.word}"
                }, horizontalArrangement = Arrangement.spacedBy(Space.lg), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(Space.hit), Alignment.Center) { LaneArrow(stage.side, color) }
                Label(stage.text, Modifier.weight(1f), Type.action, color)
            }
        }
    }
}

@Composable
private fun LaneArrow(side: Side, color: Color) {
    val lane = colors.muted
    Canvas(Modifier.size(Space.xl - Space.xs)) {
        val u = size.width / 24f
        fun mark(x: Float, y: Float, endX: Float, endY: Float) =
            drawLine(color, Offset(x*u, y*u), Offset(endX*u, endY*u), u*2, StrokeCap.Round)
        scale(if (side == Side.Right) 1f else -1f, 1f) {
            for (y in listOf(2f, 17f)) {
                drawLine(lane, Offset(12*u, y*u), Offset(12*u, (y+5)*u), u*1.5f, StrokeCap.Round)
            }
            mark(3f, 12f, 21f, 12f)
            mark(16f, 7f, 21f, 12f)
            mark(16f, 17f, 21f, 12f)
        }
    }
}

/** Keep a stable touch target so a failed delivery never shifts the route or End button. */
@Composable
internal fun HandoffLine(handoff: Handoff, retry: () -> Unit, note: String? = null) {
    val control = if (handoff == Handoff.Failed || handoff == Handoff.Away) Modifier.press(action = retry) else Modifier
    Crossfade(handoff to note, animationSpec = tween(FADE_MS), label = "Destination delivery",
        modifier = Modifier.heightIn(min = Space.hit).then(control)) { (state, words) ->
        val icon = when (state) {
            Handoff.Sending -> R.drawable.ic_send
            Handoff.OnCar -> R.drawable.ic_circle_check
            Handoff.Phone -> R.drawable.ic_smartphone
            Handoff.Failed -> R.drawable.ic_refresh_cw
            Handoff.Away -> R.drawable.ic_bluetooth
            Handoff.Unreadable -> R.drawable.ic_triangle_alert
        }
        val tint = when (state) {
            Handoff.Sending -> colors.text
            Handoff.OnCar -> colors.ink
            Handoff.Phone -> colors.muted
            Handoff.Failed -> colors.error
            Handoff.Away, Handoff.Unreadable -> colors.warn
        }
        Row(Modifier.padding(top = Space.sm, end = Space.sm).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            Glyph(icon, tint, Space.lg, if (state == Handoff.Failed) "Retry" else null)
            Label(words ?: state.label, Type.label, tint)
        }
    }
}

/** A skip or handback the car announced: shown under the maneuver for as long as the car's own notice lasts. */
@Composable
internal fun NoticeBanner(notice: Notice?) {
    // The last notice stays drawn while it fades out.
    var shown by remember { mutableStateOf(notice) }
    if (notice != null) shown = notice
    AnimatedVisibility(notice != null, enter = fadeIn(tween(FADE_MS)) + expandVertically(),
        exit = fadeOut(tween(FADE_MS)) + shrinkVertically()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter)) {
            Rule()
            Label(shown?.text.orEmpty(), Modifier.heightIn(min = Space.hit).wrapContentHeight(), Type.action,
                shown?.tone?.color ?: colors.warn)
        }
    }
}

/** An ask in the warning tone, a confirmation in the drive tone, a passed moment muted. */
internal val NoticeTone.color @Composable get() = when (this) {
    NoticeTone.Ask -> colors.warn
    NoticeTone.Done -> colors.active
    NoticeTone.Missed -> colors.muted
}
