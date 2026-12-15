package app.comma.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import app.comma.R

@Composable
fun Label(text: String, style: TextStyle, color: Color = colors.text) = Label(text, Modifier, style, color)

@Composable
fun Label(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = colors.text) {
    Text(text, modifier, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun Glyph(icon: Int, tint: Color = colors.text, size: Dp = Space.gutter, description: String? = null) {
    Icon(painterResource(icon), description, Modifier.size(size), tint = tint)
}

@Composable
fun haptic(): (Int) -> Unit {
    val view = LocalView.current
    val enabled = LocalHaptics.current
    return remember(view, enabled) { { if (enabled) view.performHapticFeedback(it) } }
}

@Composable
fun Modifier.press(enabled: Boolean = true, action: () -> Unit): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !LocalReduced.current) .945f else 1f,
        spring(dampingRatio = .68f, stiffness = 650f), label = "Press")
    val feedback = haptic()
    return graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (enabled) 1f else .4f }
        .clickable(interaction, null, enabled, role = Role.Button) {
            feedback(HapticFeedbackConstants.VIRTUAL_KEY)
            action()
        }
}

@Composable
fun RoundButton(icon: Int, label: String, enabled: Boolean = true, active: Boolean = false,
                filled: Boolean = true, onClick: () -> Unit) {
    val tone by animateColorAsState(when {
        active -> colors.active.copy(alpha = .14f)
        filled -> colors.raised
        else -> Color.Transparent
    }, label = "Control")
    Box(Modifier.size(Space.hit).press(enabled, onClick).background(tone, CircleShape), Alignment.Center) {
        Glyph(icon, if (active) colors.ink else colors.text, description = label)
    }
}

@Composable
fun ActionButton(title: String, modifier: Modifier = Modifier, icon: Int? = null, enabled: Boolean = true,
                 secondary: Boolean = false, onClick: () -> Unit) {
    val ink = if (secondary) colors.text else colors.onActive
    Row(modifier.fillMaxWidth().heightIn(min = Space.button).press(enabled, onClick)
        .background(if (secondary) colors.raised else colors.active, CircleShape)
        .padding(horizontal = Space.lg, vertical = Space.md),
        horizontalArrangement = Arrangement.spacedBy(Space.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) Glyph(icon, ink, Space.gutter - Space.xs)
        Label(title, Type.action, ink)
    }
}

@Composable
fun Rule() = HorizontalDivider(thickness = Dp.Hairline, color = colors.border)

@Composable
fun Item(icon: Int?, title: String, detail: String? = null, enabled: Boolean = true,
         tint: Color = colors.text, compact: Boolean = false, end: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().heightIn(min = if (compact) Space.hit else if (detail == null) Space.button else Space.row)
        .clip(RoundedCornerShape(Space.md)).then(if (onClick != null) Modifier.clickable(enabled = enabled,
            role = Role.Button, onClick = onClick) else Modifier)
        .alpha(if (enabled) 1f else .45f).padding(vertical = Space.sm),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.lg)) {
        if (icon != null) Glyph(icon, tint)
        Column(Modifier.weight(1f)) {
            Label(title, Type.body, tint)
            if (detail != null) Label(detail, Type.detail, colors.muted)
        }
        if (end != null) end()
        else if (onClick != null) Glyph(R.drawable.ic_chevron_right, colors.muted, Space.lg)
    }
}

@Composable
fun Toggle(icon: Int, title: String, checked: Boolean, detail: String? = null,
           enabled: Boolean = true, change: (Boolean) -> Unit) {
    Item(icon, title, detail, enabled, end = {
        Switch(checked, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(checkedThumbColor = colors.onActive, checkedTrackColor = colors.active,
                uncheckedThumbColor = colors.muted, uncheckedTrackColor = colors.raised, uncheckedBorderColor = colors.border))
    }) { change(!checked) }
}
