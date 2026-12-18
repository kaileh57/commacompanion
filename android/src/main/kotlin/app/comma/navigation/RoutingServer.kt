package app.comma.navigation

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import app.comma.CompanionApp
import app.comma.R
import app.comma.core.*
import app.comma.ui.*

/** Where the map data behind a comma's routes can be corrected. */
internal const val FIX_THE_MAP = "https://www.openstreetmap.org/fixthemap"

/**
 * The routing server for a paired comma's routes, FOSSGIS's public one unless the driver names their own, and where
 * to fix the map data the routes come from.
 */
@Composable
internal fun RoutingServer(state: CompanionState, app: CompanionApp) {
    var open by remember { mutableStateOf(false) }
    var text by remember(open) { mutableStateOf(state.routing.orEmpty()) }
    val host = (state.routing ?: Osm.VALHALLA).removePrefix("https://").substringBefore('/')
    // Above the field, so the keyboard never hides why an address is not taken.
    val wrong = open && text.isNotBlank() && routingServer(text) == null
    Item(R.drawable.ic_route, "Routing server", if (wrong) "Needs an https address" else host) { open = !open }
    if (open) {
        Entry(text, "https://…/route", R.drawable.ic_route, keyboard = KeyboardOptions(KeyboardCapitalization.None,
            autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done)) {
            text = it
            routingServer(it)?.let { address -> app.edit { s -> s.copy(routing = address) } }
        }
        Spacer(Modifier.height(Space.sm))
        if (state.routing != null) Item(R.drawable.ic_refresh_cw, "Use FOSSGIS server") {
            text = ""
            app.edit { it.copy(routing = null) }
        }
    }
    val context = LocalContext.current
    Item(R.drawable.ic_external_link, "Fix the map", Osm.ATTRIBUTION) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(FIX_THE_MAP)))
    }
}
