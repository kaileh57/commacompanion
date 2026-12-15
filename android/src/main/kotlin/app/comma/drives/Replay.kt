package app.comma.drives

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.media3.common.Player
import app.comma.core.Drive
import app.comma.core.Timeline
import app.comma.core.durationMs
import kotlinx.coroutines.android.awaitFrame
import kotlin.math.roundToLong

/** A single playhead for all lenses, the ruler and the map. The decoder is needed only for Video. */
@Stable
internal class Replay(private val length: Long, initial: Long) {
    var window by mutableStateOf(0L..length)
        private set
    var time by mutableLongStateOf(initial.coerceIn(window))
        private set
    val zoomed get() = window.first != 0L || window.last != length
    var playing by mutableStateOf(false)
        private set
    var muted by mutableStateOf(false)
    var speed by mutableFloatStateOf(1f)
        private set
    var map by mutableStateOf(false)
    var lens by mutableStateOf(Lens.Road)
    var decoder: Player? = null
    private var clipStart = 0L
    private var previousFrame = 0L

    fun seek(ms: Long) {
        time = ms.coerceIn(window)
        previousFrame = 0L
        clipStart = time / Timeline.CLIP_MS * Timeline.CLIP_MS
        decoder?.seekTo(time - clipStart)
    }

    fun zoom(selection: LongRange) {
        window = selection
        seek(selection.first)
    }

    fun clearZoom() { window = 0L..length }

    fun pause() {
        playing = false
        decoder?.pause()
    }

    fun toggle() {
        if (playing) pause() else {
            if (time >= window.last) seek(window.first)
            playing = true
        }
    }

    fun changeSpeed() {
        speed = if (speed == 4f) .5f else speed * 2
    }

    /** The packaged demo footage repeats. Keep the drive clock continuous across media boundaries. */
    fun nextClip() { clipStart += Timeline.CLIP_MS }

    suspend fun advance() {
        previousFrame = 0L
        while (playing) {
            val frame = awaitFrame()
            val next = when {
                map -> if (previousFrame == 0L) time else
                    time + ((frame - previousFrame) * speed / 1_000_000.0).roundToLong()
                else -> clipStart + (decoder?.currentPosition ?: continue)
            }
            previousFrame = frame
            if (next < window.last) time = maxOf(time, next)
            else if (zoomed) seek(window.first)
            else {
                pause()
                time = window.last
            }
        }
    }

    companion object {
        fun saver(drive: Drive) = listSaver<Replay, Any>(
            save = { listOf(it.time, it.window.first, it.window.last, it.speed, it.muted, it.map, it.lens.name) },
            restore = { list ->
                Replay(drive.durationMs, list[0] as Long).apply {
                    window = (list[1] as Long)..(list[2] as Long)
                    speed = list[3] as Float
                    muted = list[4] as Boolean
                    map = list[5] as Boolean
                    lens = Lens.valueOf(list[6] as String)
                }
            }
        )
    }
}
