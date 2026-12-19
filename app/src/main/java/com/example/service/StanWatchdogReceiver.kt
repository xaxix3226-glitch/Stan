package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import com.example.detection.StanScanRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class StanWatchdogReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        StanLogger.i("StanWatchdogReceiver", "Watchdog heartbeat received: ${intent?.action}")

        val prefs = StanPreferences(context)
        if (!prefs.isMonitoringEnabled()) {
            return
        }

        // Always re-arm first so the watchdog chain never dies during a pause
        scheduleNextWatchdog(context)

        if (prefs.isPaused()) {
            StanLogger.i("StanWatchdogReceiver", "Monitoring paused; watchdog re-armed for next heartbeat")
            return
        }

        val pendingResult = goAsync()
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "Stan:WatchdogWakeLock"
        )
        wakeLock?.acquire(30_000L) // 30s timeout

        CoroutineScope(Dispatchers.IO).launch {
            try {
                // 1. Best-effort start foreground service (falls back to StanScanRunner if blocked)
                ScreenshotMonitorService.start(context)

                // 2. Run scan directly through the single process-wide Mutex
                StanScanRunner.runScan(context, isManualScan = false)

                // 3. Execute any overdue deletions and ensure background jobs are armed
                ScreenshotDeletionScheduler.executeDeletions(context)
                StanCleanupWorker.schedulePeriodicCleanup(context)
            } catch (e: Exception) {
                StanLogger.e("StanWatchdogReceiver", "Watchdog execution failed: ${e.message}", e)
            } finally {
                try {
                    if (wakeLock?.isHeld == true) {
                        wakeLock.release()
                    }
                } catch (ignored: Exception) {}
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_WATCHDOG_CHECK = "com.example.stan.ACTION_WATCHDOG_CHECK"
        private const val WATCHDOG_INTERVAL_MS = 15 * 60 * 1000L // 15 minutes

        fun scheduleNextWatchdog(context: Context) {
            val prefs = StanPreferences(context)
            if (!prefs.isMonitoringEnabled()) {
                return
            }

            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, StanWatchdogReceiver::class.java).apply {
                action = ACTION_WATCHDOG_CHECK
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                8888,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val triggerAtMillis = System.currentTimeMillis() + WATCHDOG_INTERVAL_MS

            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (alarmManager.canScheduleExactAlarms()) {
                        alarmManager.setExactAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            triggerAtMillis,
                            pendingIntent
                        )
                    } else {
                        alarmManager.setAndAllowWhileIdle(
                            AlarmManager.RTC_WAKEUP,
                            triggerAtMillis,
                            pendingIntent
                        )
                    }
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.set(
                        AlarmManager.RTC_WAKEUP,
                        triggerAtMillis,
                        pendingIntent
                    )
                }
            } catch (e: Exception) {
                StanLogger.w("StanWatchdogReceiver", "Could not schedule watchdog alarm: ${e.message}")
            }
        }

        fun cancelWatchdog(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val intent = Intent(context, StanWatchdogReceiver::class.java).apply {
                action = ACTION_WATCHDOG_CHECK
            }
            val pendingIntent = PendingIntent.getBroadcast(
                context,
                8888,
                intent,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pendingIntent != null) {
                alarmManager.cancel(pendingIntent)
                pendingIntent.cancel()
            }
        }
    }
}
