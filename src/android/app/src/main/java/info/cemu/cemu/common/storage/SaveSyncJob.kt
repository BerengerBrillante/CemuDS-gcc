// SPDX-License-Identifier: MPL-2.0

package info.cemu.cemu.common.storage

import android.app.ActivityManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Copies the saves once the game is closed, in the app's main process. The game used to do it
 * before closing: the screen stayed stuck for seconds. If Android stops this, the saves are
 * still marked as not synced, and go at the next start.
 */
class SaveSyncJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = CoroutineScope(Dispatchers.IO).launch {
            try {
                // The game that just closed takes a moment to go.
                var waited = 0
                while (isGameRunning(applicationContext) && waited < GAME_EXIT_MS) {
                    delay(STEP_MS)
                    waited += STEP_MS.toInt()
                }
                if (isGameRunning(applicationContext)) {
                    // Another game already runs: it syncs the saves itself.
                    Log.i(TAG, "a game runs, left to it")
                } else {
                    CemuDataStorage.awaitStartupSync()
                    val synced = CemuDataStorage.syncSavesToCustomRoot(applicationContext)
                    Log.i(TAG, "saves copied: $synced")
                }
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val TAG = "SaveSyncJob"
        private const val JOB_ID = 4201
        private const val GAME_EXIT_MS = 5_000
        private const val STEP_MS = 100L

        fun isGameRunning(context: Context): Boolean =
            context.getSystemService(ActivityManager::class.java)?.runningAppProcesses.orEmpty()
                .any { it.processName.endsWith(":EmulationProcess") }

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            fun builder() = JobInfo.Builder(JOB_ID, ComponentName(context, SaveSyncJob::class.java))
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                scheduler.schedule(builder().setExpedited(true).build()) == JobScheduler.RESULT_SUCCESS
            ) return
            scheduler.schedule(builder().setOverrideDeadline(0).build())
        }
    }
}
