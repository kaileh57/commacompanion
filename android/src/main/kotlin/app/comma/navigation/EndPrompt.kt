package app.comma.navigation

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import app.comma.ui.*

@Composable
internal fun EndScrim(shown: Boolean, keep: () -> Unit) {
    AnimatedVisibility(shown, enter = fadeIn(tween(150)), exit = fadeOut(tween(150))) {
        Box(Modifier.fillMaxSize().background(colors.bg.copy(alpha = .6f))
            .clickable(interactionSource = null, indication = null, onClick = keep)
            .clearAndSetSemantics {})
    }
}

/** The back gesture swaps the contents of the existing trip bar. End still works in one tap. */
@Composable
internal fun EndPrompt(keep: () -> Unit, end: () -> Unit) {
    Column(Modifier.fillMaxWidth().semantics { paneTitle = "End drive?" }
        .padding(Space.gutter), verticalArrangement = Arrangement.spacedBy(Space.lg)) {
        Label("End drive?", Type.title)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth / LocalDensity.current.fontScale
            if (width < 260.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                    EndButton(Modifier.fillMaxWidth(), end)
                    ActionButton("Keep driving", onClick = keep)
                }
            } else Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                EndButton(Modifier.weight(if (width < 300.dp) .84f else 1f), end)
                ActionButton("Keep driving", modifier = Modifier.weight(1f), onClick = keep)
            }
        }
    }
}

@Composable
private fun EndButton(modifier: Modifier, end: () -> Unit) {
    Box(modifier.heightIn(min = Space.button).press(action = end)
        .background(colors.error.copy(.14f), CircleShape), Alignment.Center) {
        Label("End drive", Type.action, colors.error)
    }
}
