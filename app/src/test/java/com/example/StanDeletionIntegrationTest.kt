package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.ScreenshotDao
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPermissionManager
import com.example.detection.ScreenshotDetector
import com.example.service.ScreenshotDeletionScheduler
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StanDeletionIntegrationTest {

    private lateinit var context: Context
    private lateinit var db: StanDatabase
    private lateinit var dao: ScreenshotDao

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
    fun testProcessOver300ScreenshotsAtOnce() = runBlocking {
        val now = System.currentTimeMillis()
        val count = 350
        val records = (1..count).map { i ->
            ScreenshotRecord(
                mediaStoreUri = "content://media/external/images/media/$i",
                displayName = "Screenshot_Batch_$i.png",
                mimeType = "image/png",
                sizeBytes = 1_000_000L,
                detectedAt = now - 20000L,
                scheduledDeletionAt = now - 1000L, // Expired
                status = ScreenshotStatus.SCHEDULED
            )
        }

        dao.insertAll(records)

        val pending = dao.getPendingDeletions(now)
        assertEquals(350, pending.size)

        // Process all 350 expired records
        for (item in pending) {
            ScreenshotDeletionScheduler.deleteRecordMedia(context, item, dao, isForeground = true)
        }

        // In Robolectric test environment without mock MediaStore rows, non-existent URIs are marked MISSING
        val remainingPending = dao.getPendingDeletions(now)
        assertEquals(0, remainingPending.size)

        val updatedRecords = dao.getHistoryFlow()
        assertNotNull(updatedRecords)
    }

    @Test
    fun testDiagnosePermissionManagerReturnsValidState() {
        val diagnosis = StanPermissionManager.diagnose(context)
        assertNotNull(diagnosis)
        assertNotNull(diagnosis.title)
        assertNotNull(diagnosis.description)
    }
}
