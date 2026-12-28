package org.focusguard.app

import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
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
}
