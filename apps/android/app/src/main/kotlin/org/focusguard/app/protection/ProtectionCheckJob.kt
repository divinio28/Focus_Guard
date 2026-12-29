package org.focusguard.app.protection

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context

/**
 * Looks every quarter of an hour or so whether protection still runs. Android may delay it, and a
 * forced stop of the app cancels it.
 */
class ProtectionCheckJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!ProtectionStore(this).wanted) {
            cancel(this)
        } else if (ProtectionVpnService.alive) {
            startService(ProtectionVpnService.intent(this, ProtectionVpnService.ACTION_CHECK))
        } else {
            recoverProtection(this)
        }
        return false
    }

    override fun onStopJob(params: JobParameters): Boolean = false

    companion object {
        const val ID = 1
        private const val PERIOD_MS = 15 * 60_000L

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            // Scheduling again would start the quarter of an hour over.
            if (scheduler.getPendingJob(ID) != null) return
            scheduler.schedule(
                JobInfo.Builder(ID, ComponentName(context, ProtectionCheckJob::class.java))
                    .setPeriodic(PERIOD_MS)
                    .build(),
            )
        }

        fun cancel(context: Context) {
            context.getSystemService(JobScheduler::class.java).cancel(ID)
        }
    }
}
