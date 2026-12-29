package org.focusguard.app

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import org.focusguard.app.protection.ProtectionStore
import org.focusguard.app.protection.cutWanted
import org.focusguard.app.protection.freePackages
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Run a second time by CI with -Pfocusguard.appCut=true, for the parts that need it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h740dp")
class AppCutTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        pastFirstLaunch()
    }

    @Test
    fun `FOCUS GUARD, settings and emergencies are never cut`() {
        val free = freePackages(context)

        assertTrue(context.packageName in free)
        assertTrue("com.android.settings" in free)
        assertTrue("com.android.emergency" in free)
    }

    @Test
    fun `a build without app cutting ignores an earlier choice and shows nothing of it`() {
        assumeFalse(BuildConfig.APP_CUT)
        val store = ProtectionStore(context)
        store.cutApps = setOf("com.example.game")
        store.cutNow = true
        store.cutDuringFocus = true

        assertFalse(cutWanted(context))
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Protection").performClick()
            compose.onNodeWithText("Cut apps off the Internet").assertDoesNotExist()
        }
    }

    @Test
    fun `nothing is cut until an app is chosen and a moment to cut it`() {
        assumeTrue(BuildConfig.APP_CUT)
        val store = ProtectionStore(context)
        store.cutNow = true
        assertFalse(cutWanted(context))

        store.cutApps = setOf("com.example.game")
        assertTrue(cutWanted(context))

        store.cutNow = false
        store.cutDuringFocus = true
        // No focus session is running.
        assertFalse(cutWanted(context))
    }

    @Test
    @Config(sdk = [28])
    fun `before Android 10 nothing is cut and the screen says why`() {
        assumeTrue(BuildConfig.APP_CUT)
        val store = ProtectionStore(context)
        store.cutApps = setOf("com.example.game")
        store.cutNow = true
        assertFalse(cutWanted(context))

        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Protection").performClick()
            compose.onNodeWithText("This needs Android 10 or later", substring = true)
                .assertExists()
        }
    }
}
