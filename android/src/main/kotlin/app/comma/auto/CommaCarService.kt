package app.comma.auto

import android.content.Intent
import androidx.car.app.*
import androidx.car.app.model.*
import androidx.car.app.navigation.NavigationManager
import androidx.car.app.navigation.NavigationManagerCallback
import androidx.car.app.navigation.model.NavigationTemplate
import androidx.car.app.validation.HostValidator
import androidx.lifecycle.*
import app.comma.CompanionApp
import app.comma.core.*
import app.comma.navigation.placeFrom
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import app.comma.link.CarRide

class CommaCarService : CarAppService() {
    override fun createHostValidator() = HostValidator.Builder(this)
        .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build()

    override fun onCreateSession(): Session = object : Session() {
        override fun onCreateScreen(intent: Intent): Screen {
            onNewIntent(intent)
            return DriveScreen(carContext, application as CompanionApp)
        }

        override fun onNewIntent(intent: Intent) {
            val place = placeFrom(intent) ?: return
            (application as CompanionApp).edit { it.start(place, System.currentTimeMillis()) }
        }
    }
}

internal class DriveScreen(context: CarContext, private val app: CompanionApp) : Screen(context) {
    private val navigation = context.getCarService(NavigationManager::class.java)
    private val display = context.getCarService(AppManager::class.java)
    private val surface = ProjectionSurface()
    private var state: CompanionState? = null
    private var instruction: CarInstruction? = null
    private var guiding = false

    init {
        lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) {
                display.setSurfaceCallback(surface)
                navigation.setNavigationManagerCallback(object : NavigationManagerCallback {
                    override fun onStopNavigation() {
                        guiding = false
                        finishTrip()
                    }
                })
            }

            override fun onDestroy(owner: LifecycleOwner) {
                if (guiding) navigation.navigationEnded()
                navigation.clearNavigationManagerCallback()
                display.setSurfaceCallback(null)
                surface.release()
            }
        })
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                app.attachGuidance()
                try {
                    app.garage.filterNotNull().collectLatest { snapshot ->
                        state = snapshot
                        if (snapshot.active != null && !guiding) {
                            navigation.navigationStarted()
                            guiding = true
                        } else if (snapshot.active == null && guiding) {
                            navigation.navigationEnded()
                            app.voice.close()
                            guiding = false
                        }
                        do {
                            val active = snapshot.active
                            val frame = active?.let { CarRide.frame(it, System.currentTimeMillis()) }
                            instruction = if (active != null && frame != null) {
                                app.voice.update(active, frame, snapshot.voice)
                                CarInstruction(active, frame, snapshot.metric).also { navigation.updateTrip(it.trip) }
                            } else null
                            surface.render(snapshot, frame, carContext.isDarkMode)
                            invalidate()
                            if (frame == null || frame.arrived) break
                            delay(1000)
                        } while (isActive)
                    }
                } finally {
                    app.detachGuidance()
                }
            }
        }
    }

    private fun finishTrip() = app.endTrip()

    override fun onGetTemplate(): Template {
        val snapshot = state ?: return MessageTemplate.Builder("Loading garage").setLoading(true).build()
        if (!snapshot.driving) {
            val builder = MessageTemplate.Builder(snapshot.current.name).setTitle("comma")
                .setHeaderAction(Action.APP_ICON)
            if (snapshot.current.job == null) {
                builder.addAction(Action.Builder().setTitle("Start Drive").setOnClickListener {
                    app.edit { it.start(DriveSetup(), System.currentTimeMillis()) }
                }.build())
            }
            return builder.build()
        }
        return checkNotNull(instruction).template(snapshot.voice,
            { app.edit { it.copy(voice = !it.voice) } }, ::finishTrip)
    }
}
