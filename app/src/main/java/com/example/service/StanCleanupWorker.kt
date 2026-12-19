package com.example.service

import android.content.Context
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * StanCleanupWorker handles background sweeping and deletion of expired screenshots
 * and screen recordings, keeping storage clean reliably without build or version conflicts.
 */
class StanCleanupWorker(private val context: Context) {

    /**
     * Executes the cleanup sweep asynchronously.
     * Returns true if the operation completed successfully.
     */
    suspend fun doWork(): Boolean = withContext(Dispatchers.IO) {
        StanLogger.i(TAG, "Starting StanCleanupWorker sweep")
        val prefs = StanPreferences(context)
        if (!prefs.isMonitoringEnabled() || prefs.isPaused()) {
            StanLogger.i(TAG, "Monitoring is disabled or paused; skipping cleanup sweep")
            return@withContext true
        }

        try {
            // Execute all pending deletions via the deletion scheduler engine
            val count = ScreenshotDeletionScheduler.executeDeletions(context)
            StanLogger.i(TAG, "StanCleanupWorker sweep finished. Cleaned $count expired records")
            true
        } catch (e: Exception) {
            StanLogger.e(TAG, "StanCleanupWorker failed: ${e.message}", e)
            false
        }
    }

    companion object {
        private const val TAG = "StanCleanupWorker"

        /**
         * Enqueues an immediate one-time background cleanup sweep.
         */
        fun enqueueOneTimeWork(context: Context) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val worker = StanCleanupWorker(context.applicationContext)
                    worker.doWork()
                } catch (e: Exception) {
                    StanLogger.e(TAG, "Error in one-time cleanup work: ${e.message}", e)
                }
            }
        }

        /**
         * Schedules periodic background sweeps through system job scheduling and watchdog alarms.
         */
        fun schedulePeriodicWork(context: Context) {
            try {
                StanJobService.scheduleJob(context)
                StanWatchdogReceiver.scheduleNextWatchdog(context)
                StanLogger.i(TAG, "Scheduled periodic background cleanup work successfully")
            } catch (e: Exception) {
                StanLogger.w(TAG, "Failed to schedule periodic cleanup work: ${e.message}")
            }
        }

        fun schedulePeriodicCleanup(context: Context) {
            schedulePeriodicWork(context)
        }

        fun enqueueOneTimeCleanup(context: Context) {
            enqueueOneTimeWork(context)
        }
    }
}
