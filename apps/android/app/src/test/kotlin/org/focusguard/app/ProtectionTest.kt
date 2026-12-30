package org.focusguard.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ActivityScenario
import org.focusguard.app.protection.ProtectionStatus
import org.focusguard.app.protection.ProtectionBootReceiver
import org.focusguard.app.protection.ProtectionStore
import org.focusguard.app.protection.ProtectionVpnService
import org.focusguard.app.protection.Snapshot
import org.focusguard.app.protection.alertProtection
import org.focusguard.app.protection.diagnosisSummary
import org.focusguard.app.protection.protectionState
import org.focusguard.app.protection.recoverProtection
import org.focusguard.engine.ProtectionState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities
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
        ProtectionStatus.report { Snapshot() }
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
    fun `says it is active only when the witness was refused`() {
        ShadowVpnService.setPrepareResult(null)
        val up = Snapshot(tunnelUp = true)
        assertEquals(ProtectionState.OFF, protectionState(context, up))

        ProtectionStore(context).wanted = true
        assertEquals(ProtectionState.CHECKING, protectionState(context, up))
        assertEquals(
            ProtectionState.ACTIVE,
            protectionState(context, up.copy(witnessBlocked = true)),
        )
        assertEquals(
            ProtectionState.NOT_VERIFIED,
            protectionState(context, up.copy(witnessBlocked = false)),
        )
        // A refusal seen before the VPN went away proves nothing now.
        assertEquals(
            ProtectionState.STOPPED,
            protectionState(context, Snapshot(witnessBlocked = true)),
        )
        assertEquals(
            ProtectionState.STRICT_PRIVATE_DNS,
            protectionState(context, up.copy(witnessBlocked = true, strictPrivateDns = true)),
        )
        ProtectionStore(context).revoked = true
        assertEquals(
            ProtectionState.TURNED_OFF,
            protectionState(context, up.copy(witnessBlocked = true)),
        )
    }

    @Test
    fun `warns once when protection stops, and again for another reason`() {
        val manager =
            shadowOf(context.getSystemService(NotificationManager::class.java))
        alertProtection(context, ProtectionState.STOPPED)
        assertEquals(1, manager.size())
        context.getSystemService(NotificationManager::class.java).cancelAll()
        alertProtection(context, ProtectionState.STOPPED)
        assertEquals(0, manager.size())
        alertProtection(context, ProtectionState.TURNED_OFF)
        assertEquals(1, manager.size())
        alertProtection(context, ProtectionState.ACTIVE)
        assertEquals(0, manager.size())
    }

    @Test
    fun `the copied diagnosis names no site`() {
        ProtectionStore(context).apply {
            wanted = true
            block("secret-site.example")
            allow("private-exception.example")
        }

        val summary = diagnosisSummary(context, Snapshot(tunnelUp = true, dnsServers = 2))

        assertFalse(summary.contains("example"))
        assertTrue(summary.contains("2"))
    }

    @Test
    fun `brings back protection that is wanted and gone`() {
        ShadowVpnService.setPrepareResult(null)
        ProtectionStore(context).wanted = true

        recoverProtection(context)

        assertEquals(
            ProtectionVpnService.ACTION_RESTART,
            shadowOf(context).nextStartedService.action,
        )
    }

    @Test
    fun aLateStartAnnouncementSaysNothingWhenProtectionRuns() {
        ShadowVpnService.setPrepareResult(Intent("android.net.vpn.CONSENT"))
        ProtectionStore(context).wanted = true
        val service = Robolectric.buildService(ProtectionVpnService::class.java).create()
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.cancelAll()

        ProtectionBootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        assertEquals(0, shadowOf(manager).size())
        service.destroy()
    }

    @Test
    fun `takes protection up again after the phone starts`() {
        ShadowVpnService.setPrepareResult(null)
        ProtectionStore(context).wanted = true

        ProtectionBootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        assertEquals(
            ProtectionVpnService.ACTION_RESTART,
            shadowOf(context).nextStartedService.action,
        )
    }

    @Test
    fun `says after a restart that the agreement is needed again`() {
        ShadowVpnService.setPrepareResult(Intent("android.net.vpn.CONSENT"))
        ProtectionStore(context).wanted = true

        ProtectionBootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        assertNull(shadowOf(context).nextStartedService)
        val manager = context.getSystemService(NotificationManager::class.java)
        assertEquals(1, shadowOf(manager).size())
    }

    @Test
    fun `shows nothing and starts nothing after a restart if protection was off`() {
        ShadowVpnService.setPrepareResult(Intent("android.net.vpn.CONSENT"))
        ProtectionStore(context).wanted = false

        ProtectionBootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))

        assertNull(shadowOf(context).nextStartedService)
        val manager = context.getSystemService(NotificationManager::class.java)
        assertEquals(0, shadowOf(manager).size())
    }

    @Test
    fun `says only once that the phone started without the filter`() {
        ShadowVpnService.setPrepareResult(Intent("android.net.vpn.CONSENT"))
        ProtectionStore(context).wanted = true

        ProtectionBootReceiver().onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        // What the periodic check does a quarter of an hour later.
        recoverProtection(context)

        val manager = context.getSystemService(NotificationManager::class.java)
        val shown = shadowOf(manager).allNotifications.single()
        assertEquals(
            "Protection has stopped. Open FOCUS GUARD to turn it back on.",
            shown.extras.getCharSequence(Notification.EXTRA_TEXT).toString(),
        )
    }

    @Test
    fun `does not restart after the VPN was taken away`() {
        ShadowVpnService.setPrepareResult(null)
        ProtectionStore(context).apply {
            wanted = true
            revoked = true
        }

        recoverProtection(context)

        assertNull(shadowOf(context).nextStartedService)
        assertEquals(ProtectionState.TURNED_OFF, protectionState(context, Snapshot()))
    }

    @Test
    fun `says replaced only when another VPN is active`() {
        ProtectionStore(context).apply {
            wanted = true
            revoked = true
        }
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addTransportType(NetworkCapabilities.TRANSPORT_VPN)
        val manager = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        shadowOf(manager).setNetworkCapabilities(manager.allNetworks.first(), capabilities)

        assertEquals(ProtectionState.OTHER_VPN, protectionState(context, Snapshot()))
    }
}
