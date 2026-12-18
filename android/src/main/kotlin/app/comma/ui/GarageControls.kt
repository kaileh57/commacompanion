package app.comma.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*
import app.comma.R
import app.comma.core.*

enum class Page(val label: String, val icon: Int) {
    Home("Garage", R.drawable.ic_car), Access("Car Access", R.drawable.ic_car_front),
    Drives("Drives", R.drawable.ic_route), Places("Location & Nav", R.drawable.ic_map_pin),
    Device("Device & Connect", R.drawable.ic_tablet_smartphone), App("Theme & App", R.drawable.ic_settings_2),
    Review("Drive", R.drawable.ic_video)
}

enum class Panel {
    Connection, Snapshot, Prime, Model, Firehose, Pair, Ssh, Reboot, Update, Network, Signal, Place, Licenses
}

val ConnectionState.icon get() = when (this) {
    ConnectionState.Local -> R.drawable.ic_wifi
    ConnectionState.Lte -> R.drawable.ic_signal
    ConnectionState.Offline -> R.drawable.ic_wifi_off
}

@Composable
fun GarageHeader(v: VehicleState, presence: String, metric: Boolean, expanded: Boolean, toggle: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val width = maxWidth / LocalDensity.current.fontScale
    val compact = width < 360.dp
    Row(Modifier.fillMaxWidth().heightIn(min = Space.row).padding(horizontal = if (compact) Space.lg else Space.gutter),
        horizontalArrangement = Arrangement.spacedBy(Space.sm), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).press(action = toggle)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                AnimatedContent(v.name, modifier = Modifier.weight(1f, fill = false), transitionSpec = {
                    (slideInVertically { it / 2 } + fadeIn()) togetherWith (slideOutVertically { -it / 2 } + fadeOut())
                }, label = "Garage title") { name -> Label(name, if (compact) Type.title else Type.hero) }
                val angle by animateFloatAsState(if (expanded) 180f else 0f, spring(.75f, 400f), label = "Fleet")
                Box(Modifier.graphicsLayer { rotationZ = angle }) {
                    Glyph(R.drawable.ic_chevron_down, colors.muted, Space.gutter - Space.xs)
                }
            }
            // A paired comma reports its own state over Bluetooth; a demo car acts it out.
            app.comma.navigation.GarageStatus(if (v.ble) app.comma.navigation.carLive() else DemoCar.parked(v),
                metric, compact)
            Row(Modifier.padding(top = Space.xs), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                Crossfade(if (v.ble) R.drawable.ic_bluetooth else v.connection.icon, label = "Link") {
                    Glyph(it, colors.muted, Space.md)
                }
                Crossfade(if (v.ble) app.comma.link.reach() else presence, label = "Presence") {
                    Label(it, Type.small, colors.muted)
                }
            }
        }
    }
    }
}

private object Below : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
                                   popupContentSize: IntSize) = IntOffset(anchorBounds.left, anchorBounds.bottom)
}

/** The garage floats over the screen under the header, so nothing beneath it moves. */
@Composable
fun FleetMenu(state: CompanionState, shown: Boolean, width: Dp, dismiss: () -> Unit,
              select: (String) -> Unit, pair: () -> Unit) {
    val reduced = LocalReduced.current
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = shown
    if (!visible.currentState && !visible.targetState) return
    Popup(Below, dismiss, PopupProperties(focusable = true)) {
        AnimatedVisibility(visible,
            enter = if (reduced) fadeIn() else fadeIn() + expandVertically(expandFrom = Alignment.Top),
            exit = if (reduced) fadeOut() else fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top)) {
            val shape = RoundedCornerShape(Space.lg)
            Column(Modifier.width(width).padding(horizontal = Space.gutter, vertical = Space.sm).clip(shape)
                .background(colors.raised).border(Dp.Hairline, colors.border, shape)
                .heightIn(max = Space.row * 6).verticalScroll(rememberScrollState())
                .padding(horizontal = Space.lg, vertical = Space.sm)) {
                state.fleet.forEach { item ->
                    Item(item.connection.icon, item.name, item.connection.label, compact = true, end = {
                        if (item.id == state.selected) Glyph(R.drawable.ic_check, colors.active, Space.lg, "Selected")
                    }) { select(item.id) }
                    Rule()
                }
                Item(R.drawable.ic_plus, "Pair comma", compact = true, end = {}) { pair() }
            }
        }
    }
}

@Composable
fun Shortcuts(v: VehicleState, open: (Panel) -> Unit, dense: Boolean) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val width = maxWidth / LocalDensity.current.fontScale
    val small = width < 308.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        // Bluetooth carries routes and status only, so a paired comma offers just its link.
        val actions = if (v.ble) listOf(Triple(R.drawable.ic_bluetooth, "Bluetooth", Panel.Connection)) else listOf(
            Triple(R.drawable.ic_camera, if (width < 241.dp) "Snap" else "Snapshot", Panel.Snapshot),
            Triple(R.drawable.ic_crown, "Prime", Panel.Prime),
            Triple(if (v.online) R.drawable.ic_radio else R.drawable.ic_zap,
                if (v.online) v.connection.label else "Wake", Panel.Connection),
            Triple(R.drawable.ic_cpu, "Model", Panel.Model)
        )
        actions.forEach { (icon, text, panel) ->
            Column(Modifier.weight(1f).press { open(panel) }, horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Box(Modifier.size(if (dense) Space.hit else Space.button).background(colors.raised, CircleShape), Alignment.Center) {
                    Glyph(icon)
                }
                Crossfade(text, label = "Shortcut") { Label(it, if (small) Type.small else Type.label) }
            }
        }
    }
}
}
