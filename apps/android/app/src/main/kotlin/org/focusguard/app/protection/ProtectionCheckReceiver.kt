package org.focusguard.app.protection

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import android.os.SystemClock
import org.focusguard.engine.ProtectionState

/**
 * Looks every quarter of an hour or so whether protection still runs. Android may delay it, and a
 * forced stop of the app cancels it.
 */
class ProtectionCheckReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = ProtectionStore(context)
        if (!store.wanted) {
            cancel(context)
        } else if (ProtectionVpnService.alive) {
            context.startService(
                ProtectionVpnService.intent(context, ProtectionVpnService.ACTION_CHECK),
            )
        } else {
            restart(context, store)
        }
    }

    private fun restart(context: Context, store: ProtectionStore) {
        if (store.revoked) return
        val consent = VpnService.prepare(context) == null
        alertProtection(
            context,
            if (consent) ProtectionState.STOPPED else ProtectionState.NEEDS_CONSENT,
        )
        if (!consent) return
        try {
            context.startForegroundService(
                ProtectionVpnService.intent(context, ProtectionVpnService.ACTION_RESTART),
            )
        } catch (error: IllegalStateException) {
            // Android refuses to start it from the background: the notification says so.
        }
    }

    companion object {
        private fun pending(context: Context) =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, ProtectionCheckReceiver::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )

        fun schedule(context: Context) {
            context
                .getSystemService(AlarmManager::class.java)
                .setInexactRepeating(
                    AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                    AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                    pending(context),
                )
        }

        fun cancel(context: Context) {
            context.getSystemService(AlarmManager::class.java).cancel(pending(context))
        }
    }
}
