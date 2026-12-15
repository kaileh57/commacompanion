package app.comma.drives

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import app.comma.core.*
import app.comma.ui.*
import kotlin.math.max

@Composable
internal fun EventStrip(drive: Drive) {
    val palette = colors
    val events = remember(drive) { drive.events.filter { it.kind == EventKind.Engaged } }
    Canvas(Modifier.fillMaxWidth().height(Space.xs)) {
        drawEvents(palette, events, 0f, 1f, size.height)
    }
}

/** The shared model supplies intervals in drawing order, normalized to the complete drive. */
internal fun DrawScope.drawEvents(p: Palette, events: List<DriveEvent>, from: Float, to: Float, height: Float) {
    val scale = size.width / (to - from)
    drawRect(p.raised, size = Size(size.width, height))
    for (event in events) {
        val start = (maxOf(event.start, from) - from) * scale
        val end = (minOf(event.end, to) - from) * scale
        if (end <= start) continue
        val tone = when (event.kind) {
            EventKind.Engaged -> p.active.copy(alpha = .6f)
            EventKind.Overriding -> p.muted
            EventKind.Prompt -> p.warn
            EventKind.Critical -> p.error
            EventKind.Bookmark -> p.text
        }
        drawRect(tone, Offset(start, 0f), Size(max(1f, end - start), height))
    }
}
