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
import org.junit.Before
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

    @Before fun skipFirstLaunch() = pastFirstLaunch()

    @Test
    fun `a goal is kept, and removed`() {
        val context = RuntimeEnvironment.getApplication()
        assertNull(GoalStore(context).minutes)
        GoalStore(context).minutes = 90
        assertEquals(90, GoalStore(context).minutes)
        GoalStore(context).minutes = null
        assertNull(GoalStore(context).minutes)
    }

    /**
     * Only the screen is checked here. Between tests, AndroidX keeps a view model factory
     * holding the previous test's application, so its preferences cannot be read back.
     */
    @Test
    fun `a goal can be set and removed on the screen`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Progress").performClick()
            // Start from no goal, whatever an earlier test left in the factory's application.
            val set = compose.onAllNodes(androidx.compose.ui.test.hasText("Change goal"))
            if (set.fetchSemanticsNodes().isNotEmpty()) {
                compose.onNodeWithText("Change goal").performScrollTo().performClick()
                compose.onNodeWithText("Remove").performClick()
            }

            compose.onNodeWithText("Set a goal").performScrollTo().performClick()
            compose.onNodeWithText("Save").performClick()
            compose.onNodeWithText("1 h 00 a day").assertExists()

            compose.onNodeWithText("Change goal").performScrollTo().performClick()
            compose.onNodeWithText("Remove").performClick()
            compose.onNodeWithText("No goal set. It's optional.").assertIsDisplayed()
        }
    }
}
