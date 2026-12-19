package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import com.example.service.ScreenshotMonitorService
import com.example.ui.DecisionQueueManager
import com.example.ui.QuickDecisionActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class StanAppWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_OR_SCAN) {
            StanLogger.i("StanAppWidgetProvider", "Widget quick scan/toggle action tapped")
            val prefs = StanPreferences(context)
            val isMonitoring = prefs.isMonitoringEnabled() && !prefs.isPaused()

            if (!isMonitoring) {
                // Restart / resume monitoring immediately
                prefs.setMonitoringEnabled(true)
                prefs.setPauseUntil(0L)
                ScreenshotMonitorService.start(context)
            } else {
                // Trigger immediate scan for newly created screenshots or screen recordings
                ScreenshotMonitorService.triggerScan(context)
            }
            updateAllWidgets(context)
        } else if (intent.action == ACTION_QUICK_ENTER) {
            StanLogger.i("StanAppWidgetProvider", "Widget Quick Enter tapped")
            val prefs = StanPreferences(context)
            if (!prefs.isMonitoringEnabled() || prefs.isPaused()) {
                prefs.setMonitoringEnabled(true)
                prefs.setPauseUntil(0L)
            }
            // Always ensure the foreground monitoring service is running
            ScreenshotMonitorService.start(context)

            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val db = StanDatabase.getDatabase(context)
                    val activeId = DecisionQueueManager.activeRecordIdFlow.value
                    val targetRecord = if (activeId != null && activeId > 0) {
                        db.screenshotDao().getById(activeId)
                    } else {
                        db.screenshotDao().getWaitingForUser().firstOrNull()
                    }

                    withContext(Dispatchers.Main) {
                        if (targetRecord != null) {
                            StanLogger.i("StanAppWidgetProvider", "Quick Enter launching popup for pending media: ${targetRecord.displayName}")
                            DecisionQueueManager.presentScreenshot(targetRecord.id)
                            QuickDecisionActivity.launch(context, targetRecord.id)
                        } else {
                            StanLogger.i("StanAppWidgetProvider", "Quick Enter opening MainActivity (triggering scan)")
                            ScreenshotMonitorService.triggerScan(context)
                            val mainIntent = Intent(context, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                            context.startActivity(mainIntent)
                        }
                    }
                } catch (e: Exception) {
                    StanLogger.e("StanAppWidgetProvider", "Error in Quick Enter handler: ${e.message}", e)
                    val mainIntent = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    }
                    context.startActivity(mainIntent)
                } finally {
                    pendingResult.finish()
                    updateAllWidgets(context)
                }
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE_OR_SCAN = "com.example.stan.ACTION_WIDGET_ACTION"
        const val ACTION_QUICK_ENTER = "com.example.stan.ACTION_QUICK_ENTER"

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val prefs = StanPreferences(context)
            val isEnabled = prefs.isMonitoringEnabled()
            val isPaused = prefs.isPaused()
            val isMonitoring = isEnabled && !isPaused

            val views = RemoteViews(context.packageName, R.layout.widget_stan_quick_enter)

            // Status display
            if (isMonitoring) {
                views.setTextViewText(R.id.widget_status_text, "Monitoring Active")
                views.setImageViewResource(R.id.widget_status_dot, R.drawable.widget_dot_green)
                views.setTextViewText(R.id.widget_btn_action, "Scan Now")
            } else if (isPaused) {
                views.setTextViewText(R.id.widget_status_text, "Paused")
                views.setImageViewResource(R.id.widget_status_dot, R.drawable.widget_dot_orange)
                views.setTextViewText(R.id.widget_btn_action, "Resume")
            } else {
                views.setTextViewText(R.id.widget_status_text, "Stopped")
                views.setImageViewResource(R.id.widget_status_dot, R.drawable.widget_dot_red)
                views.setTextViewText(R.id.widget_btn_action, "Start")
            }

            // Quick Enter Intent -> triggers ACTION_QUICK_ENTER broadcast which launches popup or main activity
            val quickEnterIntent = Intent(context, StanAppWidgetProvider::class.java).apply {
                action = ACTION_QUICK_ENTER
            }
            val quickEnterPendingIntent = PendingIntent.getBroadcast(
                context,
                2,
                quickEnterIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_enter, quickEnterPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_root, quickEnterPendingIntent)

            // Action Intent -> Scan or Restart
            val actionIntent = Intent(context, StanAppWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_OR_SCAN
            }
            val actionPendingIntent = PendingIntent.getBroadcast(
                context,
                1,
                actionIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_action, actionPendingIntent)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        fun updateAllWidgets(context: Context) {
            try {
                val appWidgetManager = AppWidgetManager.getInstance(context)
                val thisWidget = ComponentName(context, StanAppWidgetProvider::class.java)
                val allWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget)
                for (widgetId in allWidgetIds) {
                    updateAppWidget(context, appWidgetManager, widgetId)
                }
            } catch (e: Exception) {
                StanLogger.w("StanAppWidgetProvider", "Failed to update widgets: ${e.message}")
            }
        }
    }
}
