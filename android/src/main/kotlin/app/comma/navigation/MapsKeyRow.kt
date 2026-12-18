package app.comma.navigation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import app.comma.BuildConfig
import app.comma.R
import app.comma.ui.*
import kotlinx.coroutines.launch

/**
 * The driver's own Google Maps key, for place search and routes when no comma is paired. The field never shows the
 * key: a pasted key is kept the moment it has a Google key's shape, and the row then reads "Set".
 */
@Composable
internal fun MapsKeyRow() {
    var open by remember { mutableStateOf(false) }
    var text by remember(open) { mutableStateOf("") }
    var unsaved by remember(open) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val wrong = open && text.isNotBlank() && !MapsKey.valid(text)
    val detail = when {
        wrong -> "Not a Google key"
        unsaved -> "Not saved"
        Maps.refused -> "Key refused"
        Maps.own -> "Set"
        BuildConfig.MAPS_KEY.isNotEmpty() -> "Built in"
        else -> "Not set"
    }
    Item(R.drawable.ic_key_round, "Google Maps key", detail) { open = !open }
    if (!open) return
    Entry(text, "Paste key", R.drawable.ic_key_round, hidden = true, keyboard = KeyboardOptions(KeyboardCapitalization.None,
        autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)) {
        text = it
        unsaved = false
        if (MapsKey.valid(it)) scope.launch { if (Maps.useKey(it)) open = false else unsaved = true }
    }
    Spacer(Modifier.height(Space.sm))
    if (Maps.own) Item(R.drawable.ic_trash_2, "Remove key", tint = colors.error) {
        scope.launch { if (Maps.useKey("")) open = false }
    }
}
