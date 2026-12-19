package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val recordId = intent.getLongExtra(StanNotificationHelper.EXTRA_RECORD_ID, -1L)
        val retentionName = intent.getStringExtra(StanNotificationHelper.EXTRA_RETENTION_TYPE)
        val notificationId = intent.getIntExtra(StanNotificationHelper.EXTRA_NOTIFICATION_ID, -1)

        val cancelId = if (notificationId != -1) {
            notificationId
        } else if (recordId != -1L) {
            StanNotificationHelper.decisionNotificationId(recordId)
        } else {
            -1
        }
        if (cancelId != -1) {
            StanNotificationHelper.cancelDecisionNotification(context, cancelId)
        }

        if (recordId == -1L || retentionName == null) return

        val retention = RetentionType.fromString(retentionName)
        val rawCustomDuration = intent.getLongExtra(StanNotificationHelper.EXTRA_CUSTOM_DURATION_MS, -1L)
        val customDurationMs = rawCustomDuration.takeIf { it > 0L }
        val customKey = intent.getStringExtra(StanNotificationHelper.EXTRA_CUSTOM_KEY)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                applyRetentionDecision(
                    context = context,
                    recordId = recordId,
                    retention = retention,
                    customDurationMs = customDurationMs,
                    customKey = customKey
                )
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        suspend fun applyRetentionDecision(
            context: Context,
            recordId: Long,
            retention: RetentionType,
            customDurationMs: Long? = null,
            customKey: String? = null
        ): ScreenshotRecord? = withContext(Dispatchers.IO) {
            val db = StanDatabase.getDatabase(context)
            val dao = db.screenshotDao()
            val record = dao.getById(recordId) ?: return@withContext null

            if (record.status == ScreenshotStatus.DELETED || record.status == ScreenshotStatus.MISSING) {
                com.example.detection.StanLogger.i(
                    "NotificationActionReceiver",
                    "Ignoring retention decision for ${record.status} record $recordId"
                )
                return@withContext null
            }

            val updatedRecord = when (retention) {
                RetentionType.KEEP -> {
                    ScreenshotDeletionScheduler.cancelScheduledDeletion(context, record.id)
                    record.copy(
                        status = ScreenshotStatus.KEEP,
                        retentionType = RetentionType.KEEP.name,
                        scheduledDeletionAt = null,
                        updatedAt = System.currentTimeMillis()
                    )
                }
                RetentionType.SKIP -> {
                    ScreenshotDeletionScheduler.cancelScheduledDeletion(context, record.id)
                    record.copy(
                        status = ScreenshotStatus.SKIPPED,
                        retentionType = RetentionType.SKIP.name,
                        scheduledDeletionAt = null,
                        updatedAt = System.currentTimeMillis()
                    )
                }
                RetentionType.CUSTOM -> {
                    val duration = customDurationMs ?: (60 * 60 * 1000L)
                    val now = System.currentTimeMillis()
                    val deletionTime = now + duration
                    val scheduled = record.copy(
                        status = ScreenshotStatus.SCHEDULED,
                        retentionType = customKey ?: "CUSTOM",
                        scheduledDeletionAt = deletionTime,
                        updatedAt = now
                    )
                    ScreenshotDeletionScheduler.scheduleDeletion(context, scheduled)
                    scheduled
                }
                RetentionType.TEN_MIN,
                RetentionType.ONE_HOUR,
                RetentionType.THREE_DAYS,
                RetentionType.FOURTEEN_DAYS,
                RetentionType.THIRTY_DAYS -> {
                    val duration = customDurationMs ?: retention.durationMs ?: (10 * 60 * 1000L)
                    val now = System.currentTimeMillis()
                    val deletionTime = now + duration
                    val scheduled = record.copy(
                        status = ScreenshotStatus.SCHEDULED,
                        retentionType = customKey ?: retention.name,
                        scheduledDeletionAt = deletionTime,
                        updatedAt = now
                    )
                    ScreenshotDeletionScheduler.scheduleDeletion(context, scheduled)
                    scheduled
                }
                RetentionType.NONE -> record
            }

            dao.update(updatedRecord)
            updatedRecord
        }
    }
}
