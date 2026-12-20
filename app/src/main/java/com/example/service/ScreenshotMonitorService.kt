package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.ServiceCompat
import com.example.data.StanPreferences
import com.example.detection.ScreenshotObserver
import com.example.detection.StanLogger
import com.example.detection.StanScanRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class ScreenshotMonitorService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)
    private var screenshotObserver: ScreenshotObserver? = null
    private lateinit var preferences: StanPreferences

    override fun onCreate() {
        super.onCreate()
        _isRunningFlow.value = true
        preferences = StanPreferences(this)
        StanNotificationHelper.createNotificationChannels(this)

        if (!startAsForeground()) {
            return
        }

        // Pre-warm WindowManager + ComposeView so live screenshot pop-ups attach near-instantly
        com.example.ui.QuickDecisionOverlayManager.preWarm(applicationContext)

        // Schedule OS-level background watchdogs and MediaStore trigger jobs
        StanWatchdogReceiver.scheduleNextWatchdog(this)
        StanJobService.scheduleJob(this)
        StanCleanupWorker.schedulePeriodicCleanup(this)

        // Register ContentObserver on MediaStore image and video collections
        screenshotObserver = ScreenshotObserver(this, serviceScope).also { observer ->
            contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
            contentResolver.registerContentObserver(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
        }

        // Run an initial scan to catch missed captures and run periodic sweeper
        serviceScope.launch(Dispatchers.IO) {
            StanLogger.i("ScreenshotMonitorService", "Service started, performing initial screenshot scan")
            val newItems = StanScanRunner.runScan(applicationContext)
            StanLogger.i("ScreenshotMonitorService", "Initial scan completed, found ${newItems.size} new screenshots")
            ScreenshotDeletionScheduler.executeDeletions(applicationContext)

            // Periodic sweeper: ensure every expired screenshot is reliably handled
            while (true) {
                delay(30_000L)
                if (preferences.isMonitoringEnabled() && !preferences.isPaused()) {
                    ScreenshotDeletionScheduler.executeDeletions(applicationContext)
                }
            }
        }
    }

    private fun startAsForeground(): Boolean {
        val notification = StanNotificationHelper.buildServiceNotification(
            this,
            isPaused = preferences.isPaused()
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST
                }
                ServiceCompat.startForeground(
                    this,
                    StanNotificationHelper.NOTIFICATION_SERVICE_ID,
                    notification,
                    type
                )
            } else {
                startForeground(StanNotificationHelper.NOTIFICATION_SERVICE_ID, notification)
            }
        } catch (e: Exception) {
            StanLogger.e(
                "ScreenshotMonitorService",
                "startForeground failed (${e.javaClass.simpleName}): ${e.message}",
                e
            )
            StanScanRunner.triggerAsyncScan(applicationContext)
            stopSelf()
            return false
        }
        serviceScope.launch {
            com.example.widget.StanAppWidgetProvider.updateAllWidgets(applicationContext)
        }
        return true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_SCAN_NOW) {
            serviceScope.launch(Dispatchers.IO) {
                StanLogger.i("ScreenshotMonitorService", "ACTION_SCAN_NOW received, running immediate pipeline scan")
                val found = StanScanRunner.runScan(applicationContext)
                StanLogger.i("ScreenshotMonitorService", "Manual scan completed, found ${found.size} new screenshots")
                ScreenshotDeletionScheduler.executeDeletions(applicationContext)
            }
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (preferences.isMonitoringEnabled() && !preferences.isPaused()) {
            StanLogger.i("ScreenshotMonitorService", "App task removed from recents. Scheduling keep-alive restart.")
            scheduleRestartAlarm()
        }
    }

    override fun onDestroy() {
        _isRunningFlow.value = false
        screenshotObserver?.let {
            contentResolver.unregisterContentObserver(it)
        }
        serviceJob.cancel()
        val appContext = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            com.example.widget.StanAppWidgetProvider.updateAllWidgets(appContext)
        }

        if (preferences.isMonitoringEnabled() && !preferences.isPaused()) {
            StanLogger.i("ScreenshotMonitorService", "Service destroyed while monitoring enabled. Triggering immediate restart.")
            scheduleRestartAlarm()
        }

        super.onDestroy()
    }

    private fun scheduleRestartAlarm() {
        try {
            val restartIntent = Intent(applicationContext, StanWatchdogReceiver::class.java).apply {
                action = StanWatchdogReceiver.ACTION_WATCHDOG_CHECK
            }
            val pendingIntent = PendingIntent.getBroadcast(
                applicationContext,
                9991,
                restartIntent,
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE
            )
            val alarmManager = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val restartTime = System.currentTimeMillis() + 1000L
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, restartTime, pendingIntent)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, restartTime, pendingIntent)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, restartTime, pendingIntent)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, restartTime, pendingIntent)
            }
        } catch (e: Exception) {
            StanLogger.w("ScreenshotMonitorService", "Failed to schedule restart alarm: ${e.message}")
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_SCAN_NOW = "com.example.stan.ACTION_SCAN_NOW"

        private val _isRunningFlow = MutableStateFlow(false)
        val isRunningFlow: StateFlow<Boolean> = _isRunningFlow.asStateFlow()

        fun isRunning(): Boolean = _isRunningFlow.value

        fun start(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, ScreenshotMonitorService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appContext.startForegroundService(intent)
                } else {
                    appContext.startService(intent)
                }
            } catch (e: Exception) {
                StanLogger.w(
                    "ScreenshotMonitorService",
                    "startForegroundService blocked from background (${e.javaClass.simpleName}); falling back to StanScanRunner"
                )
                StanScanRunner.triggerAsyncScan(appContext)
            }
        }

        fun stop(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, ScreenshotMonitorService::class.java)
            appContext.stopService(intent)
            StanWatchdogReceiver.cancelWatchdog(appContext)
            StanJobService.cancelJobs(appContext)
        }

        fun triggerScan(context: Context) {
            val appContext = context.applicationContext
            val intent = Intent(appContext, ScreenshotMonitorService::class.java).apply {
                action = ACTION_SCAN_NOW
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    appContext.startForegroundService(intent)
                } else {
                    appContext.startService(intent)
                }
            } catch (e: Exception) {
                StanLogger.w(
                    "ScreenshotMonitorService",
                    "triggerScan startForegroundService failed (${e.javaClass.simpleName}); falling back to StanScanRunner"
                )
                StanScanRunner.triggerAsyncScan(appContext)
            }
        }
    }
}
