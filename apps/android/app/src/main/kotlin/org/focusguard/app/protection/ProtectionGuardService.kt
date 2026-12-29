package org.focusguard.app.protection

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

/**
 * Brings the VPN back after the app's process died, for lack of memory or after a crash.
 *
 * Android does not restart the VPN service itself then: the VPN interface goes away with the
 * process, the system unbinds the service before noticing the death, and drops it from the list of
 * services to restart. A service the system never binds is restarted as usual.
 *
 * Nothing restarts an app that the user stopped from its information screen.
 */
class ProtectionGuardService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val store = ProtectionStore(this)
        if (!store.wanted || store.revoked) {
            stopSelf()
            return START_NOT_STICKY
        }
        // No intent means that Android started us again.
        if (intent == null) recoverProtection(this)
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        fun start(context: Context) {
            try {
                context.startService(Intent(context, ProtectionGuardService::class.java))
            } catch (error: IllegalStateException) {
                // The app is in the background without the VPN: the periodic check remains.
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ProtectionGuardService::class.java))
        }
    }
}
