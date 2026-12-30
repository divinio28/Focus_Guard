package org.focusguard.app.protection

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import org.focusguard.app.focus.pauseAfterRestart
import org.focusguard.app.notifications.scheduleHabitReminder
import org.focusguard.app.usage.syncUsageWatch

/**
 * After the phone starts: pauses a session that was running, and takes protection up again if the
 * user had left it on. Android has sometimes withdrawn the VPN agreement by then: one
 * notification says that nothing is filtered. If the user had turned protection off, nothing
 * starts and nothing is shown. An update of the app takes protection up again the same way.
 */
class ProtectionBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val booted = intent.action == Intent.ACTION_BOOT_COMPLETED
        if (!booted && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (booted) pauseAfterRestart(context)
        // At the start of the phone, only protection and a running session are taken care of.
        if (!booted) {
            scheduleHabitReminder(context)
            syncUsageWatch(context)
        }

        val store = ProtectionStore(context)
        if (!store.wanted) return
        ProtectionCheckJob.schedule(context)
        // Android can announce the start late, when protection already runs. Before Android 11,
        // its own VPN would then pass for another one, and a warning would say nothing filters.
        if (ProtectionVpnService.alive) return
        if (!booted) {
            recoverProtection(context)
            return
        }
        // The order matters: with a consent already given, prepare() disconnects another VPN.
        if (!otherVpnActive(context) && VpnService.prepare(context) == null) {
            // The agreement still holds: what took the VPN away before is over.
            store.revoked = false
            store.alerted = null
            recoverProtection(context)
        } else {
            alertStoppedAtBoot(context)
        }
    }
}
