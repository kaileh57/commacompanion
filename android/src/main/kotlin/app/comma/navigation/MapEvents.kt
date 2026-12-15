package app.comma.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** The four calls both map views need from the screen's lifecycle. */
internal class MapEvents(val start: () -> Unit, val resume: () -> Unit, val pause: () -> Unit, val stop: () -> Unit)

/**
 * Forwards the screen's lifecycle to a map [view] while it is on screen. A map keeps drawing for as long as
 * it can be seen: behind a system prompt, in split screen, and as a floating window during a drive.
 */
@Composable
internal fun MapLifecycle(view: Any, events: MapEvents) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(view, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> { events.start(); events.resume() }
                Lifecycle.Event.ON_STOP -> { events.pause(); events.stop() }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) { events.pause(); events.stop() }
        }
    }
}
