package com.hermessu.app.data.update

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.hermessu.app.BuildConfig
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** Schedules the background update check: about every 6 hours, on an unmetered network, also after a reboot. */
object UpdateScheduler {
    private const val JOB_ID = 7101
    private const val EVERY_MS = 6L * 60 * 60 * 1000

    fun schedule(context: Context) {
        if (BuildConfig.DEV_KEY || BuildConfig.UPDATE_URL.isEmpty()) return
        try {
            val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
            if (scheduler.getPendingJob(JOB_ID) != null) return        // keep the schedule that already exists
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, UpdateJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setPeriodic(EVERY_MS)
                .setPersisted(true)                                      // needs RECEIVE_BOOT_COMPLETED
                .build()
            scheduler.schedule(info)
        } catch (e: Exception) {
            // Never let a scheduling problem stop the app from opening.
        }
    }
}

/**
 * Runs in the background: check, download, and (only when the app is not on screen and not busy) install.
 * If the app is busy the job asks to be run again later instead of installing.
 */
class UpdateJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = scope.launch {
            var again = false
            try {
                Updater.checkAndDownload(applicationContext, manual = false)
                if (!Updater.appVisible) {
                    val s = Updater.state
                    if (s is UpdateState.Ready || s is UpdateState.Waiting) Updater.install(applicationContext)
                }
                again = Updater.state is UpdateState.Waiting
            } catch (e: CancellationException) {
                again = true
                throw e
            } catch (e: Exception) {
                again = true
            } finally {
                jobFinished(params, again)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true        // run again later; a half-finished download resumes
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
