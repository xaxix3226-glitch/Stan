package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.StanPreferences
import com.example.data.isVideo
import com.example.ui.QuickDecisionActivity
import com.example.ui.components.loadSmallMediaThumbnail

object StanNotificationHelper {

    const val LEGACY_CHANNEL_MONITORING_ID = "stan_monitoring_channel"
    const val CHANNEL_MONITORING_ID = "stan_monitoring_status_v2"
    const val CHANNEL_DECISIONS_ID = "stan_screenshot_decisions_v3"
    const val CHANNEL_DELETIONS_ID = "stan_deletion_confirmations"
    const val CHANNEL_DAILY_DIGEST_ID = "stan_daily_digest"

    const val NOTIFICATION_SERVICE_ID = 1001
    const val BASE_DECISION_NOTIFICATION_ID = 2000
    const val NOTIFICATION_DELETION_CONSENT_ID = 3001
    const val NOTIFICATION_DAILY_DIGEST_ID = 4001

    const val ACTION_SET_RETENTION = "com.example.stan.ACTION_SET_RETENTION"
    const val EXTRA_RECORD_ID = "extra_record_id"
    const val EXTRA_RETENTION_TYPE = "extra_retention_type"
    const val EXTRA_CUSTOM_DURATION_MS = "extra_custom_duration_ms"
    const val EXTRA_CUSTOM_KEY = "extra_custom_key"
    const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    const val EXTRA_OPEN_GROUP = "extra_open_group"
    const val GROUP_EXPIRING_SOON = "EXPIRING_SOON"

    fun decisionNotificationId(recordId: Long): Int {
        val positiveMod = ((recordId % 10000L) + 10000L) % 10000L
        return BASE_DECISION_NOTIFICATION_ID + positiveMod.toInt()
    }

    fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager =
                context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            // Delete legacy monitoring channel created with IMPORTANCE_LOW in older versions
            try {
                if (notificationManager.getNotificationChannel(LEGACY_CHANNEL_MONITORING_ID) != null) {
                    notificationManager.deleteNotificationChannel(LEGACY_CHANNEL_MONITORING_ID)
                }
            } catch (_: Exception) {
            }

            // Dedicated silent minimum-importance channel for persistent monitoring status
            val monitoringChannel = NotificationChannel(
                CHANNEL_MONITORING_ID,
                "Monitoring status",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Required status notification while Stan watches for screenshots. Safe to turn off here."
                setShowBadge(false)
                enableVibration(false)
                enableLights(false)
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            }

            // High-priority channel for detected screenshot decision alerts (heads-up when overlay is not granted)
            val decisionsChannel = NotificationChannel(
                CHANNEL_DECISIONS_ID,
                "Screenshot Alerts & Decisions",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts to select retention period when a new screenshot is detected"
                enableVibration(false)
                setShowBadge(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            // High-priority channel for deletion confirmation dialog when user action is required by Android OS
            val deletionsChannel = NotificationChannel(
                CHANNEL_DELETIONS_ID,
                "Screenshot Cleanup Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts to confirm deletion of expired screenshots when Media Management permission is not granted"
                setShowBadge(true)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }

            // Separate low-importance channel for the optional Daily digest notification
            val dailyDigestChannel = NotificationChannel(
                CHANNEL_DAILY_DIGEST_ID,
                "Daily digest",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Optional quiet daily summary of captures expiring in the next 24 hours"
                enableVibration(false)
                setSound(null, null)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }

            notificationManager.createNotificationChannel(monitoringChannel)
            notificationManager.createNotificationChannel(decisionsChannel)
            notificationManager.createNotificationChannel(deletionsChannel)
            notificationManager.createNotificationChannel(dailyDigestChannel)
        }
    }

    fun buildServiceNotification(context: Context, isPaused: Boolean = false): Notification {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val text = if (isPaused) {
            "Monitoring paused"
        } else {
            "Stan is monitoring for screenshots"
        }

        return NotificationCompat.Builder(context, CHANNEL_MONITORING_ID)
            .setContentTitle("Stan")
            .setContentText(text)
            .setSmallIcon(R.drawable.stan_app_icon)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    fun showScreenshotDetectedNotification(
        context: Context,
        record: ScreenshotRecord
    ) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val notificationId = decisionNotificationId(record.id)

        // Content intent opens QuickDecisionActivity for full interactive choices
        val contentIntent = Intent(context, QuickDecisionActivity::class.java).apply {
            putExtra(EXTRA_RECORD_ID, record.id)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingContentIntent = PendingIntent.getActivity(
            context,
            notificationId,
            contentIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Helper to build action pending intent
        fun createActionPendingIntent(
            retention: RetentionType,
            requestCode: Int,
            customDurationMs: Long? = null,
            customKey: String? = null
        ): PendingIntent {
            val actionIntent = Intent(context, NotificationActionReceiver::class.java).apply {
                action = ACTION_SET_RETENTION
                putExtra(EXTRA_RECORD_ID, record.id)
                putExtra(EXTRA_RETENTION_TYPE, retention.name)
                if (customDurationMs != null && customDurationMs > 0L) {
                    putExtra(EXTRA_CUSTOM_DURATION_MS, customDurationMs)
                }
                if (!customKey.isNullOrBlank()) {
                    putExtra(EXTRA_CUSTOM_KEY, customKey)
                }
                putExtra(EXTRA_NOTIFICATION_ID, notificationId)
            }
            return PendingIntent.getBroadcast(
                context,
                requestCode,
                actionIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val prefs = StanPreferences(context)
        val firstThreeMain = prefs.getMainPresets().take(3)
        val isHidden = prefs.isPrivacyModeEnabled() || com.example.security.PinLockManager.isPinEnabled(context)

        // Only load a small image thumbnail when previews are NOT hidden AND capture is NOT a video
        val thumbnailBitmap: Bitmap? = if (!isHidden && !record.isVideo) {
            loadSmallMediaThumbnail(
                context = context,
                uriString = record.mediaStoreUri,
                isVideo = false,
                sizePx = 192
            )
        } else {
            null
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_DECISIONS_ID)
            .setContentTitle(if (record.isVideo) "Screen recording saved" else "Screenshot saved")
            .setContentText("How long should Stan keep it?")
            .setSmallIcon(R.drawable.stan_app_icon)
            .setContentIntent(pendingContentIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        firstThreeMain.forEachIndexed { idx, preset ->
            val (retention, durationMs, customKey) = preset.resolveRetention()
            val actionPi = createActionPendingIntent(
                retention = retention,
                requestCode = notificationId * 10 + (idx + 1),
                customDurationMs = durationMs,
                customKey = customKey
            )
            builder.addAction(0, preset.buttonLabel, actionPi)
        }

        if (isHidden) {
            val publicVersion = NotificationCompat.Builder(context, CHANNEL_DECISIONS_ID)
                .setSmallIcon(R.drawable.stan_app_icon)
                .setContentTitle("Stan")
                .setContentText("Capture waiting for review")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            builder
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
        } else {
            thumbnailBitmap?.let {
                builder.setLargeIcon(it)
                builder.setStyle(
                    NotificationCompat.BigPictureStyle()
                        .bigPicture(it)
                        .setSummaryText("Choose how long to keep it")
                )
            }
        }

        notificationManager.notify(notificationId, builder.build())
    }

    fun cancelDecisionNotification(context: Context, notificationId: Int) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(notificationId)
    }

    fun showDeletionConsentNotification(context: Context, records: List<ScreenshotRecord>) {
        if (records.isEmpty()) return
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val recordIds = records.map { it.id }.toLongArray()
        val uris = ArrayList(records.mapNotNull {
            try { Uri.parse(it.mediaStoreUri) } catch (e: Exception) { null }
        })

        if (uris.isEmpty()) return

        val deleteIntent = Intent(context, com.example.ui.DeleteRequestActivity::class.java).apply {
            putExtra(com.example.ui.DeleteRequestActivity.EXTRA_RECORD_IDS, recordIds)
            putParcelableArrayListExtra(com.example.ui.DeleteRequestActivity.EXTRA_URIS, uris)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingDeleteIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_DELETION_CONSENT_ID,
            deleteIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val count = records.size
        val title = if (count == 1) "1 screenshot ready for deletion" else "$count screenshots ready for deletion"
        val text = "Timer expired. Tap to confirm deletion and reclaim device storage."

        val isHidden = StanPreferences(context).isPrivacyModeEnabled() || com.example.security.PinLockManager.isPinEnabled(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_DELETIONS_ID)
            .setContentTitle(title)
            .setContentText(text)
            .setSmallIcon(R.drawable.stan_app_icon)
            .setContentIntent(pendingDeleteIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .addAction(0, "Delete Now", pendingDeleteIntent)

        if (isHidden) {
            val publicVersion = NotificationCompat.Builder(context, CHANNEL_DELETIONS_ID)
                .setSmallIcon(R.drawable.stan_app_icon)
                .setContentTitle("Stan")
                .setContentText("Scheduled cleanup ready")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            builder
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setPublicVersion(publicVersion)
        }

        notificationManager.notify(NOTIFICATION_DELETION_CONSENT_ID, builder.build())
    }

    fun cancelDeletionConsentNotification(context: Context) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_DELETION_CONSENT_ID)
    }

    fun formatDailyDigestBody(
        totalItems: Int,
        screenshotCount: Int,
        recordingCount: Int
    ): String {
        val itemPhrase = if (totalItems == 1) {
            "1 item expires in the next 24 hours"
        } else {
            "$totalItems items expire in the next 24 hours"
        }
        val parts = mutableListOf<String>()
        if (screenshotCount > 0) {
            parts.add(if (screenshotCount == 1) "1 screenshot" else "$screenshotCount screenshots")
        }
        if (recordingCount > 0) {
            parts.add(if (recordingCount == 1) "1 recording" else "$recordingCount recordings")
        }
        return if (parts.isNotEmpty()) {
            "$itemPhrase (${parts.joinToString(", ")}). Review?"
        } else {
            "$itemPhrase. Review?"
        }
    }

    /**
     * Posts the quiet, privacy-safe Daily digest notification.
     * Never posts when totalItems <= 0. Never includes thumbnails or file names.
     */
    fun showDailyDigestNotification(
        context: Context,
        totalItems: Int,
        screenshotCount: Int,
        recordingCount: Int
    ): Boolean {
        if (totalItems <= 0) return false
        createNotificationChannels(context)

        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_GROUP, GROUP_EXPIRING_SOON)
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_DAILY_DIGEST_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val bodyText = formatDailyDigestBody(totalItems, screenshotCount, recordingCount)

        val publicVersion = NotificationCompat.Builder(context, CHANNEL_DAILY_DIGEST_ID)
            .setSmallIcon(R.drawable.stan_app_icon)
            .setContentTitle("Stan: items to review")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val notification = NotificationCompat.Builder(context, CHANNEL_DAILY_DIGEST_ID)
            .setSmallIcon(R.drawable.stan_app_icon)
            .setContentTitle("Stan Daily digest")
            .setContentText(bodyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(bodyText))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .build()

        notificationManager.notify(NOTIFICATION_DAILY_DIGEST_ID, notification)
        return true
    }

    fun cancelDailyDigestNotification(context: Context) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.cancel(NOTIFICATION_DAILY_DIGEST_ID)
    }
}
