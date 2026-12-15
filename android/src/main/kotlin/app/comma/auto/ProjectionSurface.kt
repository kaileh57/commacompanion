package app.comma.auto

import android.graphics.*
import android.view.Surface
import androidx.car.app.SurfaceCallback
import androidx.car.app.SurfaceContainer
import androidx.compose.ui.graphics.toArgb
import app.comma.core.*
import app.comma.navigation.driven
import app.comma.ui.palettes
import kotlin.math.roundToInt

internal class ProjectionSurface : SurfaceCallback {
    private var surface: Surface? = null
    private var state: CompanionState? = null
    private var frame: Guidance? = null
    private var dark = true
    private var visible = Rect()

    override fun onSurfaceAvailable(container: SurfaceContainer) {
        release()
        surface = container.surface
        draw()
    }
    override fun onVisibleAreaChanged(area: Rect) { visible = Rect(area); draw() }
    override fun onSurfaceDestroyed(container: SurfaceContainer) = release()
    fun release() { surface?.release(); surface = null }

    fun render(snapshot: CompanionState, guidance: Guidance?, night: Boolean) {
        state = snapshot
        frame = guidance
        dark = night
        draw()
    }

    private fun draw() {
        val target = surface?.takeIf { it.isValid } ?: return
        val snapshot = state ?: return
        val g = frame ?: return
        val canvas = try { target.lockHardwareCanvas() } catch (_: IllegalStateException) { return }
        try {
            drawRoute(canvas, snapshot, g, dark, visible)
        } finally { target.unlockCanvasAndPost(canvas) }
    }
}

/** No activity dependency. Project the current trip on the area provided by the host. */
internal fun drawRoute(canvas: Canvas, state: CompanionState, g: Guidance, dark: Boolean, visible: Rect) {
    val plan = state.active?.plan ?: return
    val theme = if (state.theme != Theme.Auto) state.theme else if (dark) Theme.Obsidian else Theme.Daylight
    val p = palettes.getValue(theme)
    val area = visible.takeUnless { it.isEmpty } ?: Rect(0, 0, canvas.width, canvas.height)
    val scale = (canvas.height / 610f).coerceIn(.6f, 3.5f)
    val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND }
    canvas.drawColor(p.block.toArgb())
    canvas.save()
    canvas.translate(area.left + area.width() * .63f, area.top + area.height() * .72f)
    canvas.scale(scale, scale)
    canvas.save()
    canvas.rotate(-g.bearing.toFloat())
    canvas.translate(-g.position.x.toFloat(), g.position.y.toFloat())
    val cx = (g.position.x / 160).roundToInt()
    val cy = (g.position.y / 160).roundToInt()
    // The simulated grid only belongs under a simulated route; a real one is drawn on its own.
    if (!plan.real) for (i in -18..18) {
        pen.strokeWidth = if (i % 3 == 0) 11f else 6f
        pen.color = if (i % 3 == 0) p.mainRoad.toArgb() else p.street.toArgb()
        val x = (cx + i) * 160f
        val y = (cy + i) * -160f
        canvas.drawLine(x, -8000f, x, 8000f, pen)
        canvas.drawLine(-8000f, y, 8000f, y, pen)
    }
    val line = Path().apply {
        moveTo(g.position.x.toFloat(), -g.position.y.toFloat())
        plan.points.drop(g.leg + 1).forEach { lineTo(it.x.toFloat(), -it.y.toFloat()) }
    }
    val behind = Path().apply {
        val driven = plan.driven(g)
        moveTo(driven.first().x.toFloat(), -driven.first().y.toFloat())
        driven.drop(1).forEach { lineTo(it.x.toFloat(), -it.y.toFloat()) }
    }
    pen.strokeWidth = 14f
    pen.color = p.driven.toArgb()
    canvas.drawPath(behind, pen)
    pen.color = p.route.toArgb()
    canvas.drawPath(line, pen)
    canvas.restore()
    val puck = Path().apply {
        moveTo(0f, -35f); lineTo(25f, 24f); lineTo(0f, 14f); lineTo(-25f, 24f); close()
    }
    pen.color = p.bg.toArgb()
    pen.strokeWidth = 9f
    canvas.drawPath(puck, pen)
    pen.style = Paint.Style.FILL
    pen.color = p.text.toArgb()
    canvas.drawPath(puck, pen)
    canvas.restore()
}
