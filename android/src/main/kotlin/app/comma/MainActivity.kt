package app.comma

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.comma.core.Place
import app.comma.navigation.placeFrom
import app.comma.ui.*

class MainActivity : ComponentActivity() {
    private var shared by mutableStateOf<Place?>(null)
    private var floating by mutableStateOf(false)
    private var driving = false

    /** During a drive, leaving the app keeps the map and the next turn on screen in a small window. */
    private fun window(auto: Boolean) = PictureInPictureParams.Builder().setAspectRatio(Rational(3, 4)).apply {
        // The map fills the screen, so the whole window is what shrinks into the corner.
        setSourceRectHint(Rect().also { window.decorView.getGlobalVisibleRect(it) })
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            setAutoEnterEnabled(auto)
            setSeamlessResizeEnabled(false)
        }
    }.build()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) shared = placeFrom(intent)
        setContent {
            val app = application as CompanionApp
            val state by app.garage.collectAsStateWithLifecycle()
            val s = state ?: return@setContent
            CommaTheme(s.theme, s.reducedMotion, s.haptics) {
                val light = colors.bg.luminance() > .5
                SideEffect {
                    val controller = WindowCompat.getInsetsController(window, window.decorView)
                    controller.isAppearanceLightStatusBars = light
                    controller.isAppearanceLightNavigationBars = light
                }
                LaunchedEffect(s.driving) {
                    driving = s.driving
                    setPictureInPictureParams(window(s.driving))
                    // A drive ended from its notification leaves nothing for the floating window to show.
                    if (!s.driving && floating) moveTaskToBack(true)
                }
                CompositionLocalProvider(LocalPip provides floating) {
                    Box(Modifier.fillMaxSize().background(colors.bg)) {
                        CompanionUi(app, s, shared) { shared = null }
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.comma.link.CarLink.started()
        // A start the system refused while the app was in the background is made now, in front.
        if ((application as CompanionApp).garage.value?.active != null && !DriveService.running) DriveService.start(this)
    }

    override fun onStop() {
        app.comma.link.CarLink.stopped()
        super.onStop()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Newer systems shrink the window by themselves as the driver swipes home.
        if (driving && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) enterPictureInPictureMode(window(true))
    }

    override fun onPictureInPictureModeChanged(inWindow: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(inWindow, newConfig)
        floating = inWindow
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shared = placeFrom(intent)
    }
}
