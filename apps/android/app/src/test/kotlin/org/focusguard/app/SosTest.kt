package org.focusguard.app

import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.focusguard.app.history.HistoryDatabase
import org.focusguard.engine.Breathing
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "en-w360dp-h740dp")
class SosTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context = RuntimeEnvironment.getApplication()

    @Before fun skipFirstLaunch() = pastFirstLaunch()

    private fun launch(block: () -> Unit) =
        ActivityScenario.launch(MainActivity::class.java).use { block() }

    private fun notes() = runBlocking {
        HistoryDatabase.get(context).sosNotes().observeAll().first().map { it.text }
    }

    @Test
    fun `one tap on the home screen starts the breathing, and one more leaves it`() = launch {
        compose.onNodeWithText("SOS: take a pause").assertIsDisplayed().performClick()
        compose.onNodeWithText("Breathe in").assertExists()
        compose.onNodeWithText("Stop the pause").assertIsDisplayed().performClick()
        compose.onNodeWithText("SOS: take a pause").assertIsDisplayed()
    }

    @Test
    fun `a note is kept on the device and can be erased`() = launch {
        compose.onNodeWithText("SOS: take a pause").performClick()
        compose.onNodeWithText("A few words").performScrollTo().performTextInput("  tired  ")
        compose.onNodeWithText("Keep this note").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("tired").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(listOf("tired"), notes())

        compose.onNodeWithText("Erase").performScrollTo().performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithText("tired").fetchSemanticsNodes().isEmpty()
        }
        assertEquals(emptyList<String>(), notes())
    }

    @Test
    fun `without animations the seconds are written`() {
        Settings.Global.putFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            0f,
        )
        launch {
            compose.onNodeWithText("SOS: take a pause").performClick()
            compose.onNodeWithText("4 s").assertExists()
        }
    }

    @Test
    fun `the rhythm comes from the core`() {
        assertEquals(true, Breathing.at(0).inhaling)
        assertEquals(1f, Breathing.at(4_000).fill)
        assertEquals(false, Breathing.at(4_000).inhaling)
    }

    @Test
    @Config(qualifiers = "fr-w640dp-h336dp-land")
    fun `the pause can be started and left in landscape with the largest text`() {
        RuntimeEnvironment.setFontScale(2f)
        launch {
            compose.onNodeWithText("SOS\u00a0: faire une pause").assertIsDisplayed().performClick()
            compose.onNodeWithText("Inspirez").assertIsDisplayed()
            compose.onNodeWithText("Arrêter la pause").assertIsDisplayed()
        }
    }
}
