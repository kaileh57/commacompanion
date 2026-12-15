package app.comma.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.*
import app.comma.R
import app.comma.core.*
import app.comma.ui.*
import kotlin.math.*

internal val Turn.icon get() = when (this) {
    Turn.Left -> R.drawable.ic_corner_up_left
    Turn.Right -> R.drawable.ic_corner_up_right
    Turn.Ahead -> R.drawable.ic_arrow_up
    Turn.Arrive -> R.drawable.ic_flag
}

@Composable
internal fun Maneuver(g: Guidance, metric: Boolean, compact: Boolean) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = if (compact) Space.sm else Space.lg),
        horizontalArrangement = Arrangement.spacedBy(Space.lg), verticalAlignment = Alignment.CenterVertically) {
        AnimatedContent(g.turn, label = "Maneuver") { turn ->
            Glyph(turn.icon, colors.active, Space.hit)
        }
        Column(Modifier.weight(1f)) {
            Label(if (g.arrived) "Arrived" else distance(g.nextMeters, metric), if (compact) Type.title else Type.hero)
            AnimatedContent(g.road, label = "Road", transitionSpec = {
                (slideInVertically { it } + fadeIn()) togetherWith (slideOutVertically { -it } + fadeOut())
            }) { Label(it, Type.body, colors.muted) }
        }
    }
}

@Composable
internal fun HeadingPuck(drop: NavDropInTransitionState, shown: Float, modifier: Modifier, arriving: Boolean) {
    val p = colors
    val settling by animateFloatAsState(if (drop.puck >= .93f) 1f else 1.23f, spring(.7f, 510f), label = "Land")
    Canvas(modifier.size(Space.row * 2).graphicsLayer {
        alpha = drop.puck * shown
        scaleX = settling
        scaleY = settling
    }) {
        val r = size.width / 2
        if (arriving && drop.ripple > 0f && drop.ripple < 1f) {
            drawCircle(p.text.copy(1 - drop.ripple), radius = r * (.28f + .68f * drop.ripple),
                style = Stroke(Space.xs.toPx() * .5f))
        }
        fun arrow(scale: Float, color: Color) {
            val w = scale * r
            val path = Path().apply {
                moveTo(r, r - w)
                lineTo(r + w * .79f, r + w * .82f)
                lineTo(r, r + w * .52f)
                lineTo(r - w * .79f, r + w * .82f)
                close()
            }
            drawPath(path, color)
            drawPath(path, color, style = Stroke(Space.xs.toPx(), join = StrokeJoin.Round))
        }
        arrow(.42f, p.bg)
        arrow(.33f, p.text)
    }
}

