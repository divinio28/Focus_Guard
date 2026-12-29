package org.focusguard.app.protection

import android.content.Context
import android.net.VpnService

/**
 * Brings back protection that the user wants and that is gone. Android may refuse to start it from
 * the background; a notification says so either way.
 */
fun recoverProtection(context: Context) {
    val store = ProtectionStore(context)
    // Restarting after a revocation, or over another VPN, would fight the user's choice.
    if (!store.wanted || store.revoked || ProtectionVpnService.alive) return
    val seen = ProtectionStatus.observed.value
    alertProtection(context, protectionState(context, seen))
    // The order matters: with a consent already given, prepare() disconnects another VPN.
    if (otherVpnActive(context) || VpnService.prepare(context) != null) return
    try {
        context.startForegroundService(
            ProtectionVpnService.intent(context, ProtectionVpnService.ACTION_RESTART),
        )
    } catch (error: IllegalStateException) {
        // Refused from the background: the notification is all that can be done.
    }
}
