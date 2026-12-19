package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Locale

object DailyDigestScheduler {

    private const val TAG = "DailyDigestScheduler"
    const val ACTION_DAILY_DIGEST = "com.example.stan.ACTION_DAILY_DIGEST"
    const val REQUEST_CODE_DAILY_DIGEST = 4001
    const val MISSED_CUTOFF_HOUR = 21 // 21:00 local time
    private const val NEXT_24H_MS = 24L * 60L * 60L * 1000L

    fun localDayKey(timeMs: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = timeMs }
        val y = cal.get(Calendar.YEAR)
        val m = cal.get(Calendar.MONTH) + 1
        val d = cal.get(Calendar.DAY_OF_MONTH)
        return String.format(Locale.US, "%04d-%02d-%02d", y, m, d)
    }

    fun scheduledTimeTodayMillis(hour: Int, minute: Int, nowMs: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    fun isPastMissedCutoff(nowMs: Long): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        return cal.get(Calendar.HOUR_OF_DAY) >= MISSED_CUTOFF_HOUR
    }

    fun computeNextTriggerMillis(hour: Int, minute: Int, nowMs: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMs) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return cal.timeInMillis
    }

    fun buildAlarmPendingIntent(context: Context, flags: Int): PendingIntent? {
        val intent = Intent(context.applicationContext, DailyDigestReceiver::class.java).apply {
            action = ACTION_DAILY_DIGEST
        }
        return PendingIntent.getBroadcast(
            context.applicationContext,
            REQUEST_CODE_DAILY_DIGEST,
            intent,
            flags or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun cancelAlarm(context: Context) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val existing = buildAlarmPendingIntent(context, PendingIntent.FLAG_NO_CREATE)
        if (existing != null) {
            alarmManager.cancel(existing)
            existing.cancel()
        }
        StanLogger.d(TAG, "Daily digest alarm cancelled")
    }

    /**
     * Cancels any previous digest alarm and sets a single one-time alarm for the next occurrence.
     * Does nothing if Daily digest is disabled.
     */
    fun scheduleNextAlarm(context: Context, nowMs: Long = System.currentTimeMillis()): Long? {
        val appContext = context.applicationContext
        val prefs = StanPreferences(appContext)
        cancelAlarm(appContext)

        if (!prefs.isDailyDigestEnabled()) {
            return null
        }

        val triggerAt = computeNextTriggerMillis(
            hour = prefs.getDailyDigestHour(),
            minute = prefs.getDailyDigestMinute(),
            nowMs = nowMs
        )
        val alarmManager = appContext.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return null
        val pi = buildAlarmPendingIntent(appContext, PendingIntent.FLAG_UPDATE_CURRENT) ?: return null

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
            StanLogger.i(TAG, "Scheduled next daily digest alarm at $triggerAt")
            return triggerAt
        } catch (e: Exception) {
            StanLogger.w(TAG, "Failed scheduling daily digest alarm: ${e.message}")
            return try {
                alarmManager.set(AlarmManager.RTC_WAKEUP, triggerAt, pi)
                triggerAt
            } catch (_: Exception) {
                null
            }
        }
    }

    fun onSettingsChanged(context: Context, nowMs: Long = System.currentTimeMillis()): Long? {
        val prefs = StanPreferences(context.applicationContext)
        return if (prefs.isDailyDigestEnabled()) {
            scheduleNextAlarm(context, nowMs)
        } else {
            cancelAlarm(context)
            StanNotificationHelper.cancelDailyDigestNotification(context)
            null
        }
    }

    /**
     * Handles either the scheduled alarm firing or device boot/wake.
     * - Enforces at most 1 digest per local calendar day.
     * - Skips missed digests if current local time is already >= 21:00.
     * - Never posts when 0 items expire in the next 24 hours.
     * - Never starts a foreground service.
     * - Always re-arms the next one-time alarm if enabled.
     *
     * Returns true if a notification was posted, false otherwise.
     */
    suspend fun handleAlarmOrWake(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
        dbOverride: StanDatabase? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val prefs = StanPreferences(appContext)
        if (!prefs.isDailyDigestEnabled()) {
            cancelAlarm(appContext)
            return@withContext false
        }

        val todayKey = localDayKey(nowMs)
        val scheduledToday = scheduledTimeTodayMillis(
            hour = prefs.getDailyDigestHour(),
            minute = prefs.getDailyDigestMinute(),
            nowMs = nowMs
        )

        var posted = false
        try {
            val alreadySentToday = prefs.getDailyDigestLastSentDay() == todayKey
            val pastCutoff = isPastMissedCutoff(nowMs)
            val isDue = nowMs >= scheduledToday

            when {
                alreadySentToday -> {
                    StanLogger.d(TAG, "Daily digest already sent for $todayKey")
                }
                pastCutoff -> {
                    StanLogger.i(TAG, "Daily digest skipped for $todayKey (past 21:00 cutoff)")
                }
                !isDue -> {
                    StanLogger.d(TAG, "Daily digest not yet due for $todayKey")
                }
                else -> {
                    val db = dbOverride ?: StanDatabase.getDatabase(appContext)
                    val counts = db.screenshotDao().getExpiringDigestCounts(nowMs + NEXT_24H_MS)
                    if (counts.totalItems > 0) {
                        posted = StanNotificationHelper.showDailyDigestNotification(
                            context = appContext,
                            totalItems = counts.totalItems,
                            screenshotCount = counts.screenshotCount,
                            recordingCount = counts.recordingCount
                        )
                        if (posted) {
                            prefs.setDailyDigestLastSentDay(todayKey)
                            StanLogger.i(
                                TAG,
                                "Posted daily digest for $todayKey (${counts.totalItems} items: ${counts.screenshotCount} shots, ${counts.recordingCount} recordings)"
                            )
                        }
                    } else {
                        StanLogger.d(TAG, "No items expiring in next 24h; suppressing empty daily digest")
                    }
                }
            }
        } finally {
            // Re-schedule the next one-time alarm. If past 21:00 today, ensure we schedule for tomorrow.
            val scheduleBase = if (nowMs < scheduledToday && !isPastMissedCutoff(nowMs)) {
                nowMs
            } else {
                maxOf(nowMs, scheduledToday) + 1_000L
            }
            scheduleNextAlarm(appContext, scheduleBase)
        }
        posted
    }
}
