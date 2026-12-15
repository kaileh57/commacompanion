package app.comma

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.comma.core.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CompanionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()
    private val app get() = ui.activity.application as CompanionApp
    private lateinit var original: CompanionState
    private var prompted: Boolean? = null
    private fun state() = app.garage.value!!
    private fun waitFor(condition: () -> Boolean) = ui.waitUntil(8000, condition)
    private fun text(s: String) = ui.onNodeWithText(s)
    private fun click(s: String) {
        waitFor { ui.onAllNodesWithText(s).fetchSemanticsNodes().isNotEmpty() }
        text(s).performClick()
        ui.waitForIdle()
    }
    @Before fun reset() {
        waitFor { app.garage.value != null }
        original = state()
        // Exercise the app without granting a system permission on the connected device.
        val prefs = app.getSharedPreferences("guidance-ui", 0)
        prompted = if (prefs.contains("prompted")) prefs.getBoolean("prompted", false) else null
        prefs.edit().putBoolean("prompted", true).apply()
        val now = System.currentTimeMillis()
        val fixture = CompanionState(createdAt = now, drives = seedDrives(now))
        app.edit { fixture }
        waitFor { state() == fixture }
        ui.waitForIdle()
    }
    @After fun restore() {
        if (::original.isInitialized) {
            val editor = app.getSharedPreferences("guidance-ui", 0).edit()
            prompted?.let { editor.putBoolean("prompted", it) } ?: editor.remove("prompted")
            editor.apply()
            app.edit { original }
            waitFor { state().selected == original.selected && state().theme == original.theme }
        }
    }

    @Test fun switchVehiclesAndShowSupportedSignals() {
        click("Car Access")
        text("Smart DSU").assertIsDisplayed()
        text("Blind spot").assertDoesNotExist()
        click("Steering")
        text("minSteerSpeed").assertIsDisplayed()
        ui.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    @Test fun changeGarageAndTheme() {
        click("2016 Prius")
        click("2022 RAV4")
        waitFor { state().current.name == "2022 RAV4" }
        click("Car Access")
        text("CAN BSM").assertIsDisplayed()
        text("Tiny Chestnut").assertDoesNotExist()
        ui.onNodeWithContentDescription("Back").performClick()
        ui.waitForIdle()
        text("Theme & App").performScrollTo().performClick()
        click("Blueprint")
        waitFor { state().theme == Theme.Blueprint }
        click("Metric units")
        waitFor { state().metric }
        assertEquals(FAST_PACE, state().pace)
        text("8×").performScrollTo().performClick()
        waitFor { state().pace == 8 }
        ui.activityRule.scenario.recreate()
        ui.waitForIdle()
        text("km · km/h").assertExists()
        assertEquals("2022 RAV4", state().current.name)
    }

    @Test fun startMuteAndEnd() {
        click("Start Drive")
        text("Where to?").assertIsDisplayed()
        // Nothing is a destination until a row is picked, so the button does nothing yet.
        click("Start Drive")
        ui.waitForIdle()
        assertFalse(state().driving)
        click("Ferry Building")
        click("Start Drive")
        waitFor { state().driving }
        waitFor { ui.onAllNodesWithText("End").fetchSemanticsNodes().isNotEmpty() }
        text("Device & Connect").assertDoesNotExist()
        ui.onNodeWithContentDescription("Mute").performClick()
        waitFor { !state().voice }
        // The handle on the trip bar pulls up every turn still ahead, ending at the destination.
        assertEquals(FAST_PACE, state().active!!.pace)
        ui.onNodeWithContentDescription("Show turns").performClick()
        waitFor { ui.onAllNodesWithContentDescription("Hide turns").fetchSemanticsNodes().isNotEmpty() }
        waitFor { ui.onAllNodesWithText("Ferry Building").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithContentDescription("Hide turns").performClick()
        waitFor { ui.onAllNodesWithContentDescription("Show turns").fetchSemanticsNodes().isNotEmpty() }
        // The back gesture asks before it ends a drive; the End button does not.
        ui.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        waitFor { ui.onAllNodesWithText("End drive?").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(state().driving)
        click("Keep driving")
        waitFor { ui.onAllNodesWithText("End drive?").fetchSemanticsNodes().isEmpty() }
        assertTrue(state().driving)
        click("End")
        waitFor { !state().driving }
        ui.waitForIdle()
        assertEquals(original.fleet.first().id, state().history.first().vehicleId)
        assertEquals(9, state().history.size)
        text("Start Drive").assertIsDisplayed()
    }

    @Test fun pickerPreservesQueryAndCancelsWithoutStarting() {
        click("Start Drive")
        text("Where to?").performTextInput("555 Market Street")
        ui.waitForIdle()
        ui.activityRule.scenario.recreate()
        ui.waitForIdle()
        ui.onNode(hasSetTextAction()).assertTextContains("555 Market Street")
        // Typed text alone is not a destination: the map shows the car and no route.
        ui.onNodeWithContentDescription("Preview route to 555 Market Street").assertDoesNotExist()
        ui.onNodeWithContentDescription("Map").assertExists()
        ui.onNodeWithContentDescription("Close picker").performClick()
        ui.waitForIdle()
        text("Snapshot").assertExists()
        assertFalse(state().driving)
        assertTrue(state().recent.isEmpty())
    }

    @Test fun previewThenConfirmChosenPlace() {
        click("Start Drive")
        text("Where to?").performTextInput("Coit")
        click("Coit Tower")
        assertFalse(state().driving)
        ui.onNodeWithContentDescription("Preview route to Coit Tower").assertIsDisplayed()
        click("Start Drive")
        waitFor { state().active?.destination == destinations[6] }
        click("End")
        waitFor { !state().driving }
    }

    @Test fun filterReviewAndBookmark() {
        click("Drives")
        ui.onNodeWithContentDescription("Filter").performClick()
        click("Preserved only")
        click("Save")
        waitFor { ui.onAllNodesWithText("Ferry Building").fetchSemanticsNodes().isEmpty() }
        click("Ocean Beach")
        ui.onNodeWithContentDescription("Lenses").performClick()
        click("Wide")
        val timeline = ui.onNodeWithContentDescription("Drive timeline")
        timeline.performTouchInput { swipe(percentOffset(.2f, .5f), percentOffset(.8f, .5f), 350) }
        timeline.performTouchInput { click(center) }
        ui.onNodeWithContentDescription("Bookmark").performClick()
        waitFor { state().history.first { it.title == "Ocean Beach" }.bookmarks.isNotEmpty() }
        assertTrue(state().history.first { it.title == "Ocean Beach" }.bookmarks.single() in 7700..8300)
        click("Map")
        ui.onNodeWithContentDescription("Drive path").assertIsDisplayed()
        ui.activityRule.scenario.recreate()
        ui.waitForIdle()
        ui.onNodeWithContentDescription("Drive path").assertIsDisplayed()
        // First Back clears the loop, keeping its position. Second Back leaves review.
        ui.onNodeWithContentDescription("Back").performClick()
        timeline.assertIsDisplayed()
        click("Files")
        text("Road camera").assertIsDisplayed()
        text("Log data").assertIsDisplayed()
        ui.onAllNodesWithText("Download").onFirst().assertIsDisplayed()
        ui.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    @Test fun uploadAndPreserveFromReview() {
        click("Drives")
        ui.onAllNodesWithText("Ferry Building").onFirst().performClick()
        click("Files")
        click("Road camera")
        waitFor { state().current.files.queue.isNotEmpty() }
        click("Upload queue")
        click("Cancel all")
        waitFor { state().current.files.queue.isEmpty() }
        ui.onNodeWithContentDescription("Back to files").performClick()
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        waitFor { ui.onAllNodesWithText("Road camera").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithContentDescription("More").performClick()
        click("Preserved")
        click("Public access")
        waitFor { state().history.first().let { it.preserve && it.public } }
    }

    @Test fun uploadMeteredLock() {
        click("Device & Connect")
        click("Firehose")
        click("Start upload")
        waitFor { state().current.upload.started != null }
        app.vehicle { it.copy(connection = ConnectionState.Lte) }
        waitFor { state().current.upload.started == null }
        text("Wi-Fi wait").assertExists()
        click("Wi-Fi only")
        waitFor { state().current.upload.started != null }
        click("Pause")
        waitFor { !state().current.upload.enabled }
    }

    @Test fun placesAndModelSelection() {
        click("Model")
        click("Fairy Tale v1.1")
        waitFor { state().current.job != null }
        waitFor { state().current.model == "Fairy Tale v1.1" }
        click("Location & Nav")
        text("Search destination").performTextInput("Coit")
        click("Coit Tower")
        click("Drive To")
        // The place goes through the picker, which shows its route before the drive can start.
        waitFor { state().active == null && ui.onAllNodesWithContentDescription("Preview route to Coit Tower").fetchSemanticsNodes().isNotEmpty() }
        click("Start Drive")
        waitFor { state().active?.destination?.name == "Coit Tower" }
    }
}
