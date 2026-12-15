package app.comma.drives

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import app.comma.core.*
import app.comma.ui.*
import kotlin.math.*

@Composable
internal fun TimelineView(drive: Drive, replay: Replay) {
    val events = remember(drive) { drive.events }
    val window = replay.window
    val span = window.last - window.first
    val p = colors
    val measure = rememberTextMeasurer()
    val feedback = haptic()
    var range by remember(window) { mutableStateOf<LongRange?>(null) }
    val progress by remember(replay) { derivedStateOf { replay.time / 1000L } }
    val description = if (replay.zoomed) "Loop" else "Drive timeline"
    Spacer(Modifier.fillMaxWidth().height(Space.hit)
        .semantics {
            contentDescription = "Drive timeline"
            stateDescription = "$description, ${(progress * 1000).playbackTime()}"
            progressBarRangeInfo = ProgressBarRangeInfo((progress * 1000).coerceIn(window).toFloat(),
                window.first.toFloat()..window.last.toFloat())
            setProgress { replay.seek(it.toLong()); true }
            if (replay.zoomed) customActions = listOf(CustomAccessibilityAction("Clear range") {
                replay.clearZoom()
                true
            })
        }.pointerInput(window) {
            awaitEachGesture {
                val down = awaitFirstDown()
                fun at(x: Float) = window.first + (span * (x / size.width).coerceIn(0f, 1f)).roundToLong()
                val start = at(down.position.x)
                var dragging = false
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (change.isConsumed) break
                    val delta = change.position - down.position
                    if (!dragging && delta.getDistance() >= viewConfiguration.touchSlop) {
                        if (abs(delta.y) > abs(delta.x)) break
                        dragging = true
                    }
                    val end = at(change.position.x)
                    if (dragging) {
                        change.consume()
                        range = min(start, end)..max(start, end)
                    }
                    if (!change.pressed) {
                        change.consume()
                        val selection = range
                        if (selection != null && selection.last - selection.first >= 250L) {
                            replay.zoom(selection)
                            feedback(HapticFeedbackConstants.CLOCK_TICK)
                        } else replay.seek(end)
                        break
                    }
                }
                range = null
            }
        }.drawWithCache {
            val strip = Space.sm.toPx()
            val duration = drive.durationMs.toFloat().coerceAtLeast(1f)
            val from = window.first / duration
            val to = window.last / duration
            val divisions = if (size.width > Space.row.toPx() * 5 * fontScale) 4 else 2
            val labels = (0..divisions).map { i ->
                val t = window.first + span * i / divisions
                val text = if (span >= 10_000L) t.playbackTime() else "${t.playbackTime()}.${t / 100 % 10}"
                measure.measure(text, Type.small.copy(color = p.muted), maxLines = 1)
            }
            fun x(ms: Long) = (ms - window.first).toFloat() / span * size.width
            onDrawBehind {
                drawEvents(p, events, from, to, strip)
                ruler(p, strip, labels)
                range?.let {
                    val left = x(it.first)
                    val right = x(it.last)
                    drawRect(p.text.copy(.16f), Offset(left, 0f), Size(right - left, size.height))
                    for (edge in listOf(left, right)) drawLine(p.text, Offset(edge, 0f), Offset(edge, size.height), density)
                }
                val head = x(replay.time).coerceIn(density, size.width - density)
                drawLine(p.text, Offset(head, 0f), Offset(head, Space.gutter.toPx()), density * 2)
            }
        })
}

private fun DrawScope.ruler(p: Palette, strip: Float, labels: List<TextLayoutResult>) {
    val divisions = labels.lastIndex
    val ticks = divisions * 6
    for (i in 0..ticks) {
        val x = (i * size.width / ticks).coerceIn(density / 2, size.width - density / 2)
        val major = i % 6 == 0
        drawLine(if (major) p.muted else p.pressed, Offset(x, strip + Space.xs.toPx()),
            Offset(x, strip + if (major) Space.md.toPx() else Space.sm.toPx()), density)
        if (major) {
            val label = labels[i / 6]
            val left = (x - label.size.width / 2f).coerceIn(0f, (size.width - label.size.width).coerceAtLeast(0f))
            drawText(label, topLeft = Offset(left, Space.gutter.toPx()))
        }
    }
}
