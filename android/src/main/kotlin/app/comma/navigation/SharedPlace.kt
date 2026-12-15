package app.comma.navigation

import android.content.Intent
import app.comma.core.Place
import app.comma.core.sharedPlace

/** Hand shared text and map intents to the offline parser. Shared URIs are never opened. */
fun placeFrom(intent: Intent?): Place? = when (intent?.action) {
    Intent.ACTION_SEND -> sharedPlace(intent.getStringExtra(Intent.EXTRA_TEXT),
        intent.getStringExtra(Intent.EXTRA_SUBJECT))
    Intent.ACTION_VIEW, "androidx.car.app.action.NAVIGATE" -> sharedPlace(intent.dataString)
    else -> null
}
