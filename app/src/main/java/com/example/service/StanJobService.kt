package com.example.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.provider.MediaStore
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import com.example.detection.StanScanRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class StanJobService : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        val jobId = params?.jobId
        val isContentTrigger = jobId == CONTENT_TRIGGER_JOB_ID
        StanLogger.i(
            "StanJobService",
            if (isContentTrigger) "MediaStore trigger content URI job fired" else "JobScheduler triggered periodic background check"
        )

        val prefs = StanPreferences(this)
        if (!prefs.isMonitoringEnabled()) {
            return false
        }

        if (isContentTrigger) {
            isContentTriggerRunning.set(true)
        }

        val triggeredUris = if (isContentTrigger) {
            params?.triggeredContentUris?.toList() ?: emptyList()
        } else {
            emptyList()
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                if (!prefs.isPaused()) {
                    StanScanRunner.runScan(
                        context = applicationContext,
                        isManualScan = false,
                        targetUris = triggeredUris
                    )
                    ScreenshotMonitorService.start(applicationContext)
                    StanCleanupWorker(applicationContext).doWork()
                }
                StanWatchdogReceiver.scheduleNextWatchdog(applicationContext)
            } catch (e: Exception) {
                StanLogger.e("StanJobService", "JobService execution error: ${e.message}", e)
            } finally {
                jobFinished(params, false)
                if (isContentTrigger) {
                    isContentTriggerRunning.set(false)
                    if (StanPreferences(applicationContext).isMonitoringEnabled()) {
                        // Re-arm AFTER jobFinished() so rescheduling the same job ID does not cancel it
                        scheduleContentTriggerJob(applicationContext)
                    }
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean {
        if (params?.jobId == CONTENT_TRIGGER_JOB_ID) {
            isContentTriggerRunning.set(false)
        }
        return true // Reschedule if aborted
    }

    companion object {
        private const val JOB_ID = 7771
        private const val CONTENT_TRIGGER_JOB_ID = 7772
        private val isContentTriggerRunning = AtomicBoolean(false)

        fun scheduleJob(context: Context) {
            val appContext = context.applicationContext
            val prefs = StanPreferences(appContext)
            if (!prefs.isMonitoringEnabled()) return

            try {
                val jobScheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val component = ComponentName(appContext, StanJobService::class.java)
                val builder = JobInfo.Builder(JOB_ID, component)
                    .setPeriodic(15 * 60 * 1000L) // 15 min periodic
                    .setPersisted(true) // Survives device reboots

                if (jobScheduler.getPendingJob(JOB_ID) == null) {
                    jobScheduler.schedule(builder.build())
                    StanLogger.i("StanJobService", "Successfully registered periodic JobScheduler job")
                }

                if (!isContentTriggerRunning.get() && jobScheduler.getPendingJob(CONTENT_TRIGGER_JOB_ID) == null) {
                    scheduleContentTriggerJob(appContext)
                }
            } catch (e: Exception) {
                StanLogger.w("StanJobService", "Unable to schedule JobService: ${e.message}")
            }
        }

        fun scheduleContentTriggerJob(context: Context) {
            val appContext = context.applicationContext
            val prefs = StanPreferences(appContext)
            if (!prefs.isMonitoringEnabled()) return

            if (isContentTriggerRunning.get()) {
                StanLogger.d("StanJobService", "Skipping content trigger schedule while job is actively running")
                return
            }

            try {
                val jobScheduler = appContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                val component = ComponentName(appContext, StanJobService::class.java)
                val builder = JobInfo.Builder(CONTENT_TRIGGER_JOB_ID, component)
                    .addTriggerContentUri(
                        JobInfo.TriggerContentUri(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                            JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
                        )
                    )
                    .addTriggerContentUri(
                        JobInfo.TriggerContentUri(
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                            JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS
                        )
                    )
                    .setTriggerContentUpdateDelay(400L)
                    .setTriggerContentMaxDelay(1500L)

                jobScheduler.schedule(builder.build())
                StanLogger.i("StanJobService", "Successfully armed MediaStore trigger content URI job")
            } catch (e: Exception) {
                StanLogger.w("StanJobService", "Unable to schedule content trigger JobService: ${e.message}")
            }
        }

        fun cancelJobs(context: Context) {
            try {
                val jobScheduler = context.applicationContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                jobScheduler.cancel(JOB_ID)
                jobScheduler.cancel(CONTENT_TRIGGER_JOB_ID)
            } catch (e: Exception) {
                StanLogger.w("StanJobService", "Unable to cancel JobService jobs: ${e.message}")
            }
        }
    }
}
