package org.focusguard.app

import android.content.Intent
import android.net.VpnService
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import org.focusguard.app.protection.FilterState
import org.focusguard.app.protection.ProtectionStatus
import org.focusguard.app.protection.ProtectionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowVpnService

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "en-w360dp-h740dp")
class ProtectionTest {
    @get:Rule val compose = createEmptyComposeRule()

    private val context
        get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        pastFirstLaunch()
        ProtectionStatus.filter.value = FilterState.STOPPED
    }

    @Test
    fun `keeps the domain of what was typed`() {
        val store = ProtectionStore(context)

        assertEquals(true, store.block(" https://www.Example.com/a?b=1 "))
        assertEquals(true, store.block("bücher.de"))
        assertEquals(false, store.block("example"))
        assertEquals(false, store.allow("192.168.0.1"))
        assertEquals(setOf("example.com", "xn--bcher-kva.de"), store.blocked)
        assertEquals(emptySet<String>(), store.allowed)

        store.unblock("example.com")
        assertEquals(setOf("xn--bcher-kva.de"), store.blocked)
    }

    @Test
    fun `a site is added and removed on the screen`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Protection").performClick()
            compose.onNodeWithText("Site to block").performScrollTo().performTextInput("nope")
            compose.onNodeWithText("Block this site").performScrollTo().performClick()
            compose.onNodeWithText("That isn't a site address. Example: example.com")
                .assertExists()

            compose.onNodeWithText("Site to block").performTextInput(".example.org")
            compose.onNodeWithText("Block this site").performScrollTo().performClick()
            compose.onNodeWithText("nope.example.org").assertExists()

            compose.onNodeWithContentDescription("Remove nope.example.org")
                .performScrollTo()
                .performClick()
            compose.onNodeWithText("nope.example.org").assertDoesNotExist()
        }
    }

    @Test
    fun `explains the VPN before Android asks, and starts nothing without agreement`() {
        ShadowVpnService.setPrepareResult(Intent("android.net.vpn.CONSENT"))
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            compose.onNodeWithText("Protection").performClick()
            compose.onNodeWithText("Turn on").performClick()
            compose.onNodeWithText("Before Android asks you").assertExists()

            compose.onNodeWithText("Cancel").performClick()

            compose.onNodeWithText("Before Android asks you").assertDoesNotExist()
            scenario.onActivity { activity ->
                assertNull(shadowOf(activity).nextStartedActivityForResult)
                assertNull(shadowOf(context).nextStartedService)
            }
        }
        // Back to "consent given" for the other tests.
        ShadowVpnService.setPrepareResult(null)
        assertNull(VpnService.prepare(context))
    }

    @Test
    fun `never claims to protect when the filter stopped`() {
        ProtectionStatus.filter.value = FilterState.FAILED
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithText("Protection").performClick()

            compose.onNodeWithText("The filter stopped").assertExists()
            compose.onNodeWithText("Turn on").assertExists()
        }
    }
}
