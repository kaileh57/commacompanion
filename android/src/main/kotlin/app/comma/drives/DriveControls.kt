package app.comma.drives

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.*
import app.comma.R
import app.comma.ui.*

internal fun Modifier.driveClick(label: String? = null, click: () -> Unit) =
    clickable(interactionSource = null, indication = null, role = Role.Button, onClickLabel = label, onClick = click)

@Composable
internal fun DriveIcon(icon: Int, label: String, selected: Boolean = false, click: () -> Unit) {
    val background = if (selected) Modifier.background(colors.pressed, CircleShape)
        .semantics { stateDescription = "Active" } else Modifier
    Box(Modifier.size(Space.hit).then(background).driveClick(click = click), Alignment.Center) {
        Glyph(icon, description = label)
    }
}

@Composable
internal fun DriveHeader(title: String, back: () -> Unit) {
    Row(Modifier.padding(start = Space.md, end = Space.gutter, top = Space.sm, bottom = Space.sm)
        .fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
        DriveIcon(R.drawable.ic_arrow_left, "Back", click = back)
        Text(title, style = if (title == Page.Drives.label) Type.title else Type.action, color = colors.text)
    }
}

@Composable
internal fun DriveAction(label: String, modifier: Modifier = Modifier, primary: Boolean = false, click: () -> Unit) {
    val surface = if (primary) colors.text else colors.raised
    Box(modifier.heightIn(min = Space.button).background(surface, CircleShape).driveClick(click = click),
        Alignment.Center) {
        Label(label, Type.action, if (primary) colors.bg else colors.text)
    }
}

@Composable
internal fun DriveSwitch(text: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = Space.row)
        .toggleable(checked, interactionSource = null, indication = null,
            enabled = enabled, role = Role.Switch, onValueChange = change),
        horizontalArrangement = Arrangement.spacedBy(Space.lg), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = if (enabled) colors.text else colors.muted, style = Type.body)
        Box(Modifier.size(Space.hit, Space.xl - Space.xs).clip(CircleShape)
            .background(if (checked) colors.text else colors.pressed).padding(Space.xs),
            if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.fillMaxHeight().aspectRatio(1f)
                .background(if (checked) colors.raised else colors.muted, CircleShape))
        }
    }
}
