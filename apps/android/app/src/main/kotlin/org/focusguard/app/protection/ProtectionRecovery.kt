package org.focusguard.app.protection

import android.content.Context
import android.net.VpnService

/**
 * Brings back protection that the user wants and that is gone. Android may refuse, or the user's
 * agreement may be needed again: a notification then says where things stand.
 */
fun recoverProtection(context: Context) {
    val store = ProtectionStore(context)
    // Restarting after a revocation would fight the user's choice.
    if (!store.wanted || store.revoked) return
    if (ProtectionVpnService.alive) {
        // Opening the app is a chance to read the networks again, should one have been missed.
        try {
            context.startService(
                ProtectionVpnService.intent(context, ProtectionVpnService.ACTION_CHECK),
            )
        } catch (error: IllegalStateException) {
            // From the background Android may refuse: the running watch reads them too.
        }
        return
    }
    // The order matters: with a consent already given, prepare() disconnects another VPN.
    if (!otherVpnActive(context) && VpnService.prepare(context) == null) {
        try {
            context.startForegroundService(
                ProtectionVpnService.intent(context, ProtectionVpnService.ACTION_RESTART),
            )
            return
        } catch (error: IllegalStateException) {
            // Refused from the background: the notification is all that can be done.
        }
    }
    alertProtection(context, protectionState(context, ProtectionStatus.observed.value))
}
