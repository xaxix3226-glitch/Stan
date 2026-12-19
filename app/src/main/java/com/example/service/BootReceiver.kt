package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        StanLogger.i("BootReceiver", "Received broadcast: $action")
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_TIME_CHANGED
        ) {
            val pendingResult = goAsync()

            val prefs = StanPreferences(context)
            if (prefs.isMonitoringEnabled() && prefs.isOnboardingCompleted()) {
                ScreenshotMonitorService.start(context)
                ScreenshotMonitorService.triggerScan(context)
                StanWatchdogReceiver.scheduleNextWatchdog(context)
                StanJobService.scheduleJob(context)
                StanCleanupWorker.schedulePeriodicCleanup(context)
            }

            // Execute any overdue deletions and reschedule future ones
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val now = System.currentTimeMillis()
                    // 1. Process overdue
                    ScreenshotDeletionScheduler.executeDeletions(context)

                    // 2. Reschedule future active scheduled deletions
                    val db = StanDatabase.getDatabase(context)
                    val allPending = db.screenshotDao().getPendingDeletions(Long.MAX_VALUE)
                    for (record in allPending) {
                        if ((record.scheduledDeletionAt ?: 0L) > now) {
                            ScreenshotDeletionScheduler.scheduleDeletion(context, record)
                        }
                    }

                    // 3. Re-arm daily digest alarm (and post missed digest if before 21:00)
                    DailyDigestScheduler.handleAlarmOrWake(context, nowMs = now, dbOverride = db)
                } catch (e: Exception) {
                    StanLogger.e("BootReceiver", "Error during boot handling", e)
                } finally {
                    pendingResult?.finish()
                }
            }
        }
    }
}
