package com.example

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.RetentionType
import com.example.data.ScreenshotDao
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.service.NotificationActionReceiver
import com.example.service.ScreenshotDeletionScheduler
import com.example.service.StanNotificationHelper
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StanDatabaseAndSchedulerTest {

    private lateinit var db: StanDatabase
    private lateinit var dao: ScreenshotDao
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, StanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.screenshotDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun testInsertAndRetrieveRecord() = runBlocking {
        val now = System.currentTimeMillis()
        val record = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/101",
            displayName = "Screenshot_20260919.png",
            mimeType = "image/png",
            sizeBytes = 1024L * 500,
            relativePath = "Pictures/Screenshots/",
            detectedAt = now,
            scheduledDeletionAt = now + 600000L,
            retentionType = RetentionType.TEN_MIN.name,
            status = ScreenshotStatus.SCHEDULED
        )

        val id = dao.insert(record)
        assertTrue(id > 0)

        val fetched = dao.getById(id)
        assertNotNull(fetched)
        assertEquals("Screenshot_20260919.png", fetched?.displayName)
        assertEquals(ScreenshotStatus.SCHEDULED, fetched?.status)
    }

    @Test
    fun testPendingDeletionsQuery() = runBlocking {
        val now = 1000000L

        val expiredRecord = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/201",
            displayName = "expired.png",
            mimeType = "image/png",
            detectedAt = now - 700000L,
            scheduledDeletionAt = now - 100000L, // Expired in past
            retentionType = RetentionType.TEN_MIN.name,
            status = ScreenshotStatus.SCHEDULED
        )

        val futureRecord = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/202",
            displayName = "future.png",
            mimeType = "image/png",
            detectedAt = now,
            scheduledDeletionAt = now + 3600000L, // Expiring in 1 hour
            retentionType = RetentionType.ONE_HOUR.name,
            status = ScreenshotStatus.SCHEDULED
        )

        val keptRecord = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/203",
            displayName = "kept.png",
            mimeType = "image/png",
            detectedAt = now,
            scheduledDeletionAt = null,
            retentionType = RetentionType.KEEP.name,
            status = ScreenshotStatus.KEEP
        )

        dao.insert(expiredRecord)
        dao.insert(futureRecord)
        dao.insert(keptRecord)

        val pending = dao.getPendingDeletions(now)
        assertEquals(1, pending.size)
        assertEquals("expired.png", pending[0].displayName)
    }

    @Test
    fun testNonExistentFileHandling_marksAsMissing() = runBlocking {
        // When a screenshot was already manually deleted or moved
        val record = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/999999",
            displayName = "already_deleted.png",
            mimeType = "image/png",
            detectedAt = System.currentTimeMillis(),
            scheduledDeletionAt = System.currentTimeMillis() - 1000L,
            status = ScreenshotStatus.SCHEDULED
        )
        val id = dao.insert(record)
        val inserted = record.copy(id = id)

        ScreenshotDeletionScheduler.deleteRecordMedia(context, inserted, dao)

        val updated = dao.getById(id)
        assertNotNull(updated)
        assertEquals(ScreenshotStatus.MISSING, updated?.status)
    }

    @Test
    fun testCountsAndStatsFlow() = runBlocking {
        val record1 = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/301",
            displayName = "sc1.png",
            mimeType = "image/png",
            sizeBytes = 2_000_000L,
            status = ScreenshotStatus.SCHEDULED
        )
        val record2 = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/302",
            displayName = "sc2.png",
            mimeType = "image/png",
            sizeBytes = 3_000_000L,
            status = ScreenshotStatus.DELETED,
            deletedAt = System.currentTimeMillis()
        )
        val record3 = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/303",
            displayName = "sc3.png",
            mimeType = "image/png",
            sizeBytes = 1_000_000L,
            status = ScreenshotStatus.KEEP
        )

        dao.insert(record1)
        dao.insert(record2)
        dao.insert(record3)

        assertEquals(1, dao.getScheduledCountFlow().first())
        assertEquals(1, dao.getCleanedCountFlow().first())
        assertEquals(1, dao.getKeptCountFlow().first())
        assertEquals(3_000_000L, dao.getTotalCleanedBytesFlow().first())
        assertEquals(3, dao.getTotalTrackedCountFlow().first())
    }

    @Test
    fun testFailedDeletionRetryRespectsSixHourBackoff() = runBlocking {
        val now = 100_000_000L
        val sixHoursMs = 6 * 60 * 60 * 1000L

        val recentFail = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/401",
            displayName = "recent_fail.png",
            mimeType = "image/png",
            scheduledDeletionAt = now - 60_000L,
            status = ScreenshotStatus.DELETION_FAILED,
            updatedAt = now - 60_000L // Failed 1 minute ago
        )
        val oldFail = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/402",
            displayName = "old_fail.png",
            mimeType = "image/png",
            scheduledDeletionAt = now - sixHoursMs - 60_000L,
            status = ScreenshotStatus.DELETION_FAILED,
            updatedAt = now - sixHoursMs - 1_000L // Failed > 6 hours ago
        )

        dao.insert(recentFail)
        dao.insert(oldFail)

        assertEquals(0, dao.getPendingDeletions(now).size)
        val retryList = dao.getPendingDeletionsWithRetry(now, now - sixHoursMs)
        assertEquals(1, retryList.size)
        assertEquals("old_fail.png", retryList[0].displayName)
    }

    @Test
    fun testApplyRetentionDecisionIgnoresDeletedAndMissing() = runBlocking {
        val deletedRecord = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/501",
            displayName = "deleted.png",
            mimeType = "image/png",
            status = ScreenshotStatus.DELETED
        )
        val missingRecord = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/502",
            displayName = "missing.png",
            mimeType = "image/png",
            status = ScreenshotStatus.MISSING
        )
        val deletedId = dao.insert(deletedRecord)
        val missingId = dao.insert(missingRecord)

        assertNull(NotificationActionReceiver.applyRetentionDecision(context, deletedId, RetentionType.TEN_MIN))
        assertNull(NotificationActionReceiver.applyRetentionDecision(context, missingId, RetentionType.ONE_HOUR))

        assertEquals(ScreenshotStatus.DELETED, dao.getById(deletedId)?.status)
        assertEquals(ScreenshotStatus.MISSING, dao.getById(missingId)?.status)
    }

    @Test
    fun testPrivacyModeDefaultsOn() {
        val prefs = StanPreferences(context)
        assertTrue(prefs.isPrivacyModeEnabled())
        assertTrue(prefs.privacyModeFlow.value)
    }

    @Test
    fun testNotificationHiddenSetsPrivateVisibilityAndGenericPublicVersion() {
        val prefs = StanPreferences(context)
        prefs.setPrivacyModeEnabled(true)

        val record = ScreenshotRecord(
            id = 77L,
            mediaStoreUri = "content://media/external/images/media/77",
            displayName = "Screenshot_secret.png",
            mimeType = "image/png"
        )
        StanNotificationHelper.createNotificationChannels(context)
        StanNotificationHelper.showScreenshotDetectedNotification(context, record)

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val posted = shadowOf(nm).getNotification(StanNotificationHelper.decisionNotificationId(77L))
        assertNotNull(posted)
        assertEquals(Notification.VISIBILITY_PRIVATE, posted.visibility)
        assertNotNull(posted.publicVersion)
        assertNull(posted.getLargeIcon())
    }
}
