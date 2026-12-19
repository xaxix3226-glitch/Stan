package com.example

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.service.BootReceiver
import com.example.service.DailyDigestScheduler
import com.example.service.StanNotificationHelper
import com.example.ui.screens.CleanedPeriod
import com.example.ui.screens.buildLast7DaysBuckets
import com.example.ui.screens.formatAverageDuration
import com.example.ui.screens.formatStorageSize
import com.example.ui.screens.periodStartTimestamp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CleanedStatsAndDailyDigestTest {

    private lateinit var context: Context
    private lateinit var db: StanDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, StanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val prefs = StanPreferences(context)
        prefs.setDailyDigestEnabled(false)
        prefs.setDailyDigestTime(9, 0)
        prefs.setDailyDigestLastSentDay("")
        DailyDigestScheduler.cancelAlarm(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancelAll()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun localTimeMs(daysOffsetFromNow: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, daysOffsetFromNow)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    // -------------------------------------------------------------------------
    // CLEANED STORAGE-STATS TESTS
    // -------------------------------------------------------------------------

    @Test
    fun cleanedStats_emptyDatabase_returnsEmptyState() = runTest {
        val dao = db.screenshotDao()
        val now = localTimeMs(0, 12, 0)
        val summary = dao.getCleanedSummaryFlow(periodStartTimestamp(CleanedPeriod.SEVEN_DAYS, now)).first()
        val daily = dao.getDailyCleanedStatsSinceFlow(periodStartTimestamp(CleanedPeriod.SEVEN_DAYS, now)).first()
        val buckets = buildLast7DaysBuckets(daily, now)

        assertEquals(0, summary.totalItems)
        assertEquals(0L, summary.totalBytes)
        assertEquals(0, summary.screenshotCount)
        assertEquals(0, summary.recordingCount)
        assertNull(summary.avgLifetimeMs)
        assertEquals(7, buckets.size)
        assertTrue(buckets.all { it.totalBytes == 0L && it.itemCount == 0 })
        assertTrue(buckets.last().isToday)
        assertEquals("0 MB", formatStorageSize(0L))
        assertEquals("—", formatAverageDuration(null))
    }

    @Test
    fun cleanedStats_multipleDays_groupsCorrectlyPerDay() = runTest {
        val dao = db.screenshotDao()
        val now = localTimeMs(0, 15, 0)
        val todayMs = localTimeMs(0, 10, 0)
        val yesterdayMs = localTimeMs(-1, 14, 0)
        val threeDaysAgoMs = localTimeMs(-3, 9, 0)
        val mb = 1024L * 1024L

        dao.insertAll(
            listOf(
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/101",
                    displayName = "shot1.png",
                    mimeType = "image/png",
                    sizeBytes = 2L * mb,
                    detectedAt = todayMs - 3_600_000L, // 1 hour lifetime
                    deletedAt = todayMs,
                    status = ScreenshotStatus.DELETED
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/video/media/102",
                    displayName = "rec1.mp4",
                    mimeType = "video/mp4",
                    sizeBytes = 10L * mb,
                    detectedAt = todayMs - 3 * 3_600_000L, // 3 hours lifetime
                    deletedAt = todayMs,
                    status = ScreenshotStatus.DELETED
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/103",
                    displayName = "shot_yesterday.png",
                    mimeType = "image/png",
                    sizeBytes = 5L * mb,
                    detectedAt = yesterdayMs - 2 * 3_600_000L,
                    deletedAt = yesterdayMs,
                    status = ScreenshotStatus.DELETED
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/104",
                    displayName = "shot_old_zero_size.png",
                    mimeType = "image/png",
                    sizeBytes = 0L, // Legacy entry lacking size
                    detectedAt = threeDaysAgoMs - 2 * 3_600_000L,
                    deletedAt = threeDaysAgoMs,
                    status = ScreenshotStatus.DELETED
                )
            )
        )

        val rows = dao.getDailyCleanedStatsSinceFlow(periodStartTimestamp(CleanedPeriod.SEVEN_DAYS, now)).first()
        val buckets = buildLast7DaysBuckets(rows, now)

        assertEquals(7, buckets.size)
        // Today (index 6): 2 MB + 10 MB = 12 MB, 2 items
        assertEquals(12L * mb, buckets[6].totalBytes)
        assertEquals(2, buckets[6].itemCount)
        assertTrue(buckets[6].isToday)
        // Yesterday (index 5): 5 MB, 1 item
        assertEquals(5L * mb, buckets[5].totalBytes)
        assertEquals(1, buckets[5].itemCount)
        assertFalse(buckets[5].isToday)
        // 3 days ago (index 3): 0 bytes, 1 item
        assertEquals(0L, buckets[3].totalBytes)
        assertEquals(1, buckets[3].itemCount)

        val summary = dao.getCleanedSummaryFlow(periodStartTimestamp(CleanedPeriod.SEVEN_DAYS, now)).first()
        assertEquals(4, summary.totalItems)
        assertEquals(17L * mb, summary.totalBytes)
        assertEquals(3, summary.screenshotCount)
        assertEquals(1, summary.recordingCount)
        // Average of (1h, 3h, 2h, 2h) = 2h
        assertEquals("2h", formatAverageDuration(summary.avgLifetimeMs))
    }

    @Test
    fun cleanedStats_excludesFailedMissingAndActiveRecords() = runTest {
        val dao = db.screenshotDao()
        val now = localTimeMs(0, 12, 0)
        val mb = 1024L * 1024L

        dao.insertAll(
            listOf(
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/201",
                    displayName = "ok.png",
                    mimeType = "image/png",
                    sizeBytes = 3L * mb,
                    deletedAt = now,
                    status = ScreenshotStatus.DELETED
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/202",
                    displayName = "failed.png",
                    mimeType = "image/png",
                    sizeBytes = 50L * mb,
                    deletedAt = now,
                    status = ScreenshotStatus.DELETION_FAILED
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/203",
                    displayName = "missing.png",
                    mimeType = "image/png",
                    sizeBytes = 25L * mb,
                    deletedAt = now,
                    status = ScreenshotStatus.MISSING
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/204",
                    displayName = "scheduled.png",
                    mimeType = "image/png",
                    sizeBytes = 10L * mb,
                    deletedAt = null,
                    status = ScreenshotStatus.SCHEDULED
                )
            )
        )

        val summary = dao.getCleanedSummaryFlow(periodStartTimestamp(CleanedPeriod.ALL_TIME, now)).first()
        assertEquals(1, summary.totalItems)
        assertEquals(3L * mb, summary.totalBytes)
        assertEquals(1, summary.screenshotCount)
        assertEquals(0, summary.recordingCount)
    }

    @Test
    fun cleanedStats_periodToggleChangesTotals() = runTest {
        val dao = db.screenshotDao()
        val now = localTimeMs(0, 12, 0)
        val mb = 1024L * 1024L

        dao.insertAll(
            listOf(
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/301",
                    displayName = "recent.png",
                    mimeType = "image/png",
                    sizeBytes = 2L * mb,
                    deletedAt = localTimeMs(-2, 12, 0),
                    status = ScreenshotStatus.DELETED
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/302",
                    displayName = "month.png",
                    mimeType = "image/png",
                    sizeBytes = 8L * mb,
                    deletedAt = localTimeMs(-15, 12, 0),
                    status = ScreenshotStatus.DELETED
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/303",
                    displayName = "old.png",
                    mimeType = "image/png",
                    sizeBytes = 20L * mb,
                    deletedAt = localTimeMs(-60, 12, 0),
                    status = ScreenshotStatus.DELETED
                )
            )
        )

        val seven = dao.getCleanedSummaryFlow(periodStartTimestamp(CleanedPeriod.SEVEN_DAYS, now)).first()
        val thirty = dao.getCleanedSummaryFlow(periodStartTimestamp(CleanedPeriod.THIRTY_DAYS, now)).first()
        val all = dao.getCleanedSummaryFlow(periodStartTimestamp(CleanedPeriod.ALL_TIME, now)).first()

        assertEquals(1, seven.totalItems)
        assertEquals(2L * mb, seven.totalBytes)
        assertEquals(2, thirty.totalItems)
        assertEquals(10L * mb, thirty.totalBytes)
        assertEquals(3, all.totalItems)
        assertEquals(30L * mb, all.totalBytes)

        assertEquals("512.0 KB", formatStorageSize(512L * 1024L))
        assertEquals("256.5 MB", formatStorageSize((256.5 * 1024.0 * 1024.0).toLong()))
        assertEquals("1.13 GB", formatStorageSize((1158.8 * 1024.0 * 1024.0).toLong()))
        assertEquals("1.50 GB", formatStorageSize((1.5 * 1024.0 * 1024.0 * 1024.0).toLong()))
    }

    // -------------------------------------------------------------------------
    // DAILY DIGEST NOTIFICATION TESTS
    // -------------------------------------------------------------------------

    @Test
    fun dailyDigest_noExpiringItems_postsNoNotification() = runTest {
        val prefs = StanPreferences(context)
        prefs.setDailyDigestEnabled(true)
        prefs.setDailyDigestTime(9, 0)

        val morning10am = localTimeMs(0, 10, 0)
        // Insert item expiring in 48 hours (outside next 24h window)
        db.screenshotDao().insert(
            ScreenshotRecord(
                mediaStoreUri = "content://media/external/images/media/401",
                displayName = "later.png",
                mimeType = "image/png",
                status = ScreenshotStatus.SCHEDULED,
                scheduledDeletionAt = morning10am + 48L * 3_600_000L
            )
        )

        val posted = DailyDigestScheduler.handleAlarmOrWake(context, nowMs = morning10am, dbOverride = db)
        assertFalse(posted)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(shadowOf(nm).allNotifications.isEmpty())
    }

    @Test
    fun dailyDigest_itemsPresent_postsOnePrivateQuietNotificationWithCounts() = runTest {
        val prefs = StanPreferences(context)
        prefs.setDailyDigestEnabled(true)
        prefs.setDailyDigestTime(9, 0)

        val morning10am = localTimeMs(0, 10, 0)
        db.screenshotDao().insertAll(
            listOf(
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/501",
                    displayName = "secret_bank_shot1.png",
                    mimeType = "image/png",
                    status = ScreenshotStatus.SCHEDULED,
                    scheduledDeletionAt = morning10am + 2L * 3_600_000L
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/502",
                    displayName = "secret_shot2.png",
                    mimeType = "image/png",
                    status = ScreenshotStatus.SCHEDULED,
                    scheduledDeletionAt = morning10am + 5L * 3_600_000L
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/503",
                    displayName = "secret_shot3.png",
                    mimeType = "image/png",
                    status = ScreenshotStatus.SCHEDULED,
                    scheduledDeletionAt = morning10am + 12L * 3_600_000L
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/video/media/504",
                    displayName = "secret_rec1.mp4",
                    mimeType = "video/mp4",
                    status = ScreenshotStatus.SCHEDULED,
                    scheduledDeletionAt = morning10am + 4L * 3_600_000L
                ),
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/video/media/505",
                    displayName = "secret_rec2.mp4",
                    mimeType = "video/mp4",
                    status = ScreenshotStatus.SCHEDULED,
                    scheduledDeletionAt = morning10am + 20L * 3_600_000L
                )
            )
        )

        val firstPost = DailyDigestScheduler.handleAlarmOrWake(context, nowMs = morning10am, dbOverride = db)
        assertTrue(firstPost)

        // Calling again on the same day must NOT post a second notification
        val secondPost = DailyDigestScheduler.handleAlarmOrWake(context, nowMs = morning10am + 3_600_000L, dbOverride = db)
        assertFalse(secondPost)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val notifications = shadowOf(nm).allNotifications
        assertEquals(1, notifications.size)

        val notif = notifications.first()
        assertEquals(StanNotificationHelper.CHANNEL_DAILY_DIGEST_ID, notif.channelId)
        assertEquals(Notification.VISIBILITY_PRIVATE, notif.visibility)
        assertNotNull(notif.publicVersion)
        assertEquals("Stan: items to review", notif.publicVersion.extras.getString(Notification.EXTRA_TITLE))

        val body = notif.extras.getString(Notification.EXTRA_TEXT) ?: ""
        assertEquals("5 items expire in the next 24 hours (3 screenshots, 2 recordings). Review?", body)
        // Must never leak file names
        assertFalse(body.contains("secret_"))

        // Channel must be low importance
        val channel = nm.getNotificationChannel(StanNotificationHelper.CHANNEL_DAILY_DIGEST_ID)
        assertNotNull(channel)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)

        // Tapping opens Expiring Soon
        val contentIntent = shadowOf(notif.contentIntent).savedIntent
        assertEquals(
            StanNotificationHelper.GROUP_EXPIRING_SOON,
            contentIntent.getStringExtra(StanNotificationHelper.EXTRA_OPEN_GROUP)
        )
    }

    @Test
    fun dailyDigest_toggleOff_cancelsAlarm() {
        val prefs = StanPreferences(context)
        prefs.setDailyDigestEnabled(true)
        prefs.setDailyDigestTime(9, 0)
        DailyDigestScheduler.onSettingsChanged(context, nowMs = localTimeMs(0, 8, 0))

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertNotNull(DailyDigestScheduler.buildAlarmPendingIntent(context, PendingIntent.FLAG_NO_CREATE))
        assertTrue(shadowOf(am).scheduledAlarms.isNotEmpty())

        // Toggle OFF
        prefs.setDailyDigestEnabled(false)
        DailyDigestScheduler.onSettingsChanged(context, nowMs = localTimeMs(0, 8, 5))

        assertNull(DailyDigestScheduler.buildAlarmPendingIntent(context, PendingIntent.FLAG_NO_CREATE))
        assertTrue(shadowOf(am).scheduledAlarms.isEmpty())
    }

    @Test
    fun dailyDigest_reboot_rearmsAlarm() {
        val prefs = StanPreferences(context)
        prefs.setDailyDigestEnabled(true)
        prefs.setDailyDigestTime(9, 0)
        prefs.setMonitoringEnabled(false) // Keep boot test focused on Daily digest alarm
        DailyDigestScheduler.cancelAlarm(context)
        assertNull(DailyDigestScheduler.buildAlarmPendingIntent(context, PendingIntent.FLAG_NO_CREATE))

        val receiver = BootReceiver()
        receiver.onReceive(context, Intent(Intent.ACTION_BOOT_COMPLETED))
        // Wait briefly for BootReceiver's IO coroutine
        val deadline = System.currentTimeMillis() + 3_000L
        while (DailyDigestScheduler.buildAlarmPendingIntent(context, PendingIntent.FLAG_NO_CREATE) == null &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(50L)
        }
        assertNotNull(DailyDigestScheduler.buildAlarmPendingIntent(context, PendingIntent.FLAG_NO_CREATE))
    }

    @Test
    fun dailyDigest_timeChanged_cancelsOldAlarmAndSetsNewOne() {
        val prefs = StanPreferences(context)
        prefs.setDailyDigestEnabled(true)
        val now = localTimeMs(0, 8, 0)

        prefs.setDailyDigestTime(9, 0)
        val firstTrigger = DailyDigestScheduler.onSettingsChanged(context, nowMs = now)
        assertEquals(localTimeMs(0, 9, 0), firstTrigger)

        prefs.setDailyDigestTime(14, 30)
        val updatedTrigger = DailyDigestScheduler.onSettingsChanged(context, nowMs = now)
        assertEquals(localTimeMs(0, 14, 30), updatedTrigger)

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertEquals(1, shadowOf(am).scheduledAlarms.size)
        @Suppress("DEPRECATION")
        val actualTrigger = shadowOf(am).scheduledAlarms.first().triggerAtTime
        assertEquals(localTimeMs(0, 14, 30), actualTrigger)
    }

    @Test
    fun dailyDigest_missedTimePast2100_skipsTodayAndSchedulesTomorrow() = runTest {
        val prefs = StanPreferences(context)
        prefs.setDailyDigestEnabled(true)
        prefs.setDailyDigestTime(9, 0)

        val lateNight = localTimeMs(0, 21, 30)
        db.screenshotDao().insert(
            ScreenshotRecord(
                mediaStoreUri = "content://media/external/images/media/601",
                displayName = "expiring.png",
                mimeType = "image/png",
                status = ScreenshotStatus.SCHEDULED,
                scheduledDeletionAt = lateNight + 2L * 3_600_000L
            )
        )

        val posted = DailyDigestScheduler.handleAlarmOrWake(context, nowMs = lateNight, dbOverride = db)
        assertFalse(posted)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertTrue(shadowOf(nm).allNotifications.isEmpty())

        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        assertEquals(1, shadowOf(am).scheduledAlarms.size)
        @Suppress("DEPRECATION")
        val nextTrigger = shadowOf(am).scheduledAlarms.first().triggerAtTime
        assertEquals(localTimeMs(1, 9, 0), nextTrigger)
    }
}
