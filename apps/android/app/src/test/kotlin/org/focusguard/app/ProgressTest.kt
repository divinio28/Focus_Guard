package org.focusguard.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ActivityScenario
import org.focusguard.app.history.GoalStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h740dp")
class ProgressTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun `a goal can be set, changed and removed`() {
        val store = GoalStore(RuntimeEnvironment.getApplication())
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Progress").performClick()

            compose.onNodeWithText("Set a goal").performScrollTo().performClick()
            compose.onNodeWithText("Save").performClick()
            assertEquals(60, store.minutes)
            compose.onNodeWithText("1 h 00 a day").assertExists()

            compose.onNodeWithText("Change goal").performScrollTo().performClick()
            compose.onNodeWithText("Remove").performClick()
            assertNull(store.minutes)
            compose.onNodeWithText("No goal set. It's optional.").assertIsDisplayed()
        }
    }
}
