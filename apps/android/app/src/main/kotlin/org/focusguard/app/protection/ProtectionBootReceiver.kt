package org.focusguard.app.protection

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Takes protection up again after the phone starts, or after the app is updated. Android has
 * sometimes withdrawn the VPN agreement by then: a notification says that nothing is filtered.
 */
class ProtectionBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        val store = ProtectionStore(context)
        if (!store.wanted) return
        // A revocation concerns the session that ended: after a new start, say it again.
        if (store.revoked) {
            alertProtection(context, protectionState(context, Snapshot()))
            return
        }
        store.alerted = null
        ProtectionCheckJob.schedule(context)
        recoverProtection(context)
    }
}
