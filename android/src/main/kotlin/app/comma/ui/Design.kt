package app.comma.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.comma.core.Theme

object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val gutter = 24.dp
    val xl = 32.dp
    val hit = 48.dp
    val button = 56.dp
    val row = 64.dp
    val maxWidth = 600.dp
}

/**
 * Each platform speaks in its own voice: Roboto here, as the rest of Android does, and San Francisco in the
 * iOS app. Sizes, weights and line heights are shared between the two.
 */
private val roboto = FontFamily.Default

object Type {
    private fun style(size: Int, line: Int, weight: Int, tracking: Float = 0f) = TextStyle(
        fontFamily = roboto, fontSize = size.sp, lineHeight = line.sp, fontWeight = FontWeight(weight),
        letterSpacing = tracking.sp, fontFeatureSettings = "tnum",
    )
    val hero = style(32, 40, 600, -.5f)
    val display = style(40, 48, 600, -.75f)
    val title = style(24, 32, 600, -.25f)
    val action = style(16, 24, 600)
    val body = style(16, 24, 500)
    val detail = style(14, 20, 400)
    val small = style(12, 16, 500)
    val label = style(14, 20, 500)
}

val LocalPalette = staticCompositionLocalOf { palettes.getValue(Theme.Obsidian) }
val colors: Palette @Composable get() = LocalPalette.current
val LocalReduced = staticCompositionLocalOf { false }
val LocalHaptics = staticCompositionLocalOf { true }
/** True while the app is a small floating window over another app. */
val LocalPip = staticCompositionLocalOf { false }

@Composable
fun CommaTheme(theme: Theme, reduced: Boolean, haptics: Boolean, content: @Composable () -> Unit) {
    val day = theme == Theme.Daylight || theme == Theme.Auto && !isSystemInDarkTheme()
    val target = palettes.getValue(if (day) Theme.Daylight else if (theme == Theme.Auto) Theme.Obsidian else theme)
    @Composable fun tone(c: Color) = animateColorAsState(c, spring(stiffness = 270f), label = "Palette").value
    val p = if (reduced) target else target.copy(
        bg = tone(target.bg), hero = tone(target.hero), raised = tone(target.raised), pressed = tone(target.pressed),
        text = tone(target.text), muted = tone(target.muted), border = tone(target.border), mesh = tone(target.mesh),
        active = tone(target.active), ink = tone(target.ink), onActive = tone(target.onActive)
    )
    val scheme = (if (day) lightColorScheme() else darkColorScheme()).copy(
        primary = p.ink, onPrimary = p.onActive, background = p.bg, onBackground = p.text, surface = p.bg,
        onSurface = p.text, onSurfaceVariant = p.muted, surfaceContainerLow = p.raised, outline = p.border,
        primaryContainer = p.active, onPrimaryContainer = p.onActive, error = p.error
    )
    CompositionLocalProvider(LocalPalette provides p, LocalReduced provides reduced, LocalHaptics provides haptics) {
        MaterialTheme(colorScheme = scheme, typography = Typography(bodyLarge = Type.body, bodyMedium = Type.detail),
            content = content)
    }
}
