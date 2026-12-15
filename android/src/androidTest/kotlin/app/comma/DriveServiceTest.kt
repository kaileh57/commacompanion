package app.comma

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.comma.core.*
import org.junit.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DriveServiceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = ui.activity.application as CompanionApp
    private lateinit var original: CompanionState
    private fun waitFor(condition: () -> Boolean) = ui.waitUntil(8000, condition)

    @Before fun reset() {
        waitFor { app.garage.value != null }
        original = app.garage.value!!
        val now = System.currentTimeMillis()
        app.edit { CompanionState(createdAt = now, drives = seedDrives(now)) }
        waitFor { app.garage.value?.active == null && !DriveService.running }
    }
    @After fun restore() {
        app.edit { original }
        waitFor { app.garage.value == original }
    }

    @Test fun guidanceServiceFollowsTheDrive() {
        app.edit { it.start(destinations.first(), System.currentTimeMillis()) }
        waitFor { app.garage.value?.driving == true && DriveService.running }
        app.edit { it.finish(System.currentTimeMillis()) }
        waitFor { app.garage.value?.driving == false && !DriveService.running }
    }
}
