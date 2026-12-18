package app.comma.devices

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import app.comma.R
import app.comma.core.CompanionState
import app.comma.core.VehicleState
import app.comma.link.CarLink
import app.comma.link.Link
import app.comma.link.Pairing
import app.comma.link.reach
import app.comma.ui.*

private const val DIGITS = 8

/**
 * Pairs with a comma through sunnypilot's own Connect phone screen: the driver types its eight-digit code, checks the
 * six digits the comma then shows beside Allow, and taps Allow there.
 */
@Composable
internal fun PairComma(state: CompanionState, close: () -> Unit) {
    val pairing by CarLink.pairing.collectAsState()
    var code by rememberSaveable { mutableStateOf("") }
    var started by rememberSaveable { mutableStateOf(false) }
    val bluetooth = rememberBluetoothAsk { CarLink.pair(code) }
    LaunchedEffect(pairing, state.fleet) {
        if (started && pairing == Pairing.Idle && state.fleet.any { it.ble }) close()
    }
    // Closing the sheet ends a pairing under way too, so it cannot fail later and hold the radio.
    DisposableEffect(Unit) { onDispose { if (CarLink.pairing.value != Pairing.Idle) CarLink.stopPairing() } }
    fun pair() {
        started = true
        if (CarLink.allowed()) CarLink.pair(code) else bluetooth.ask()
    }
    SheetTitle("Pair comma", "Code from Connect phone on the comma")
    when (val p = pairing) {
        Pairing.Finding -> Item(R.drawable.ic_bluetooth, "Finding comma")
        is Pairing.Check -> {
            Label("${p.digits.take(3)} ${p.digits.drop(3)}", Type.hero, colors.ink)
            Spacer(Modifier.height(Space.sm))
            Label("Tap Allow on the comma if it shows these", Type.detail, colors.muted)
            Spacer(Modifier.height(Space.lg))
            ActionButton("Cancel", secondary = true) { CarLink.stopPairing() }
        }
        else -> {
            CodeField(code) { code = it }
            if (p is Pairing.Failed) Item(R.drawable.ic_x, p.why, tint = colors.error)
            else if (bluetooth.denied && !CarLink.allowed()) Item(R.drawable.ic_x, "Nearby devices not allowed", tint = colors.error)
            Spacer(Modifier.height(Space.lg))
            ActionButton(if (p is Pairing.Failed) "Try again" else "Pair", enabled = code.length == DIGITS, onClick = ::pair)
        }
    }
}

@Composable
private fun CodeField(value: String, change: (String) -> Unit) {
    val bg = colors.pressed
    TextField(value, { typed -> change(typed.filter(Char::isDigit).take(DIGITS)) },
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Space.lg)), singleLine = true, textStyle = Type.title,
        placeholder = { Label("8-digit code", Type.detail, colors.muted) },
        leadingIcon = { Glyph(R.drawable.ic_key_round, colors.muted, Space.gutter - Space.xs) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        colors = TextFieldDefaults.colors(unfocusedContainerColor = bg, focusedContainerColor = bg,
            unfocusedTextColor = colors.text, focusedTextColor = colors.text,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
}

/** The paired comma's link: whether it is in reach, and the way to forget it on this phone. */
@Composable
internal fun CommaConnection(close: () -> Unit) {
    val link by CarLink.link.collectAsState()
    val bluetooth = rememberBluetoothAsk { CarLink.retry() }
    val (name, detail) = when (val l = link) {
        is Link.Connected -> l.name to "Connected"
        is Link.Searching -> l.name to "Looking for the comma"
        is Link.Offline -> l.name to l.why.ifEmpty { "Not in reach" }
        Link.NeedsPermission -> "comma" to "Bluetooth permission needed"
        Link.Unpaired -> "comma" to "Not paired"
    }
    SheetTitle(name, "Bluetooth · $detail")
    if (link is Link.NeedsPermission) Item(R.drawable.ic_bluetooth, "Allow Nearby devices") { bluetooth.ask() }
    if (link is Link.Offline) Item(R.drawable.ic_refresh_cw, "Connect now") { CarLink.retry() }
    Item(R.drawable.ic_trash_2, "Forget comma", tint = colors.error) {
        CarLink.forget()
        close()
    }
}

/** A paired comma's page: only what its Bluetooth link reports. */
@Composable
internal fun CommaPage(v: VehicleState, nav: Router) {
    ScrollPage {
        Item(R.drawable.ic_bluetooth, "comma four", "Bluetooth · ${reach()}") { nav.open(Panel.Connection) }
        Rule()
        Item(R.drawable.ic_car, "Car", v.params.platform.ifEmpty { "Not read yet" })
        Rule()
        Item(R.drawable.ic_scan, "Dongle ID", v.id)
        if (v.serial.isNotBlank()) {
            Rule()
            Item(R.drawable.ic_tablet_smartphone, "Serial", v.serial)
        }
    }
}
