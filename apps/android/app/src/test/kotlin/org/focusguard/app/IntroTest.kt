package org.focusguard.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import org.focusguard.app.ui.screens.IntroStore
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h740dp")
class IntroTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val store = IntroStore(RuntimeEnvironment.getApplication())

    private fun launch(block: () -> Unit) =
        ActivityScenario.launch(MainActivity::class.java).use { block() }

    @Test
    fun `can be skipped and does not come back`() {
        launch { compose.onNodeWithText("Skip").performScrollTo().performClick() }
        assertTrue(store.seen)
        launch { compose.onNodeWithText("Choose a duration").assertExists() }
    }

    @Test
    fun `can be read to the end`() = launch {
        compose.onNodeWithText("Next").performScrollTo().performClick()
        compose.onNodeWithText("Next").performScrollTo().performClick()
        compose.onNodeWithText("Get started").performScrollTo().performClick()
        compose.onNodeWithText("Ready to focus?").assertIsDisplayed()
    }
}
