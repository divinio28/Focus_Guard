package org.focusguard.app

import android.content.ComponentName
import android.content.pm.ActivityInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    /** Android 11 and lower finish the root activity on back, and the session with it. */
    @Test
    @Config(sdk = [30])
    fun `back keeps the activity and its session before Android 12`() {
        Robolectric.buildActivity(MainActivity::class.java).use { controller ->
            val activity = controller.setup().get()

            activity.onBackPressedDispatcher.onBackPressed()

            assertFalse(activity.isFinishing)
        }
    }

    /**
     * An installer's "Open" button and the launcher icon send different intents.
     * In the standard mode the second one stacks a new activity over the first,
     * which hides the running session.
     */
    @Test
    @Config(sdk = [30])
    fun `opening the app again reuses the activity on top`() {
        val context = RuntimeEnvironment.getApplication()
        val activity =
            context.packageManager.getActivityInfo(
                ComponentName(context, MainActivity::class.java),
                0,
            )

        assertEquals(ActivityInfo.LAUNCH_SINGLE_TOP, activity.launchMode)
    }
}
