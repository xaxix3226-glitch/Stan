package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import com.example.data.AfterSavingCropMode
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.data.canOfferEditInPopup
import com.example.detection.ScreenshotDetector
import com.example.detection.StanScanRunner
import com.example.service.NotificationActionReceiver
import com.example.ui.CropRectNorm
import com.example.ui.CropSaveManager
import com.example.ui.CropSaveResult
import com.example.ui.EditScreenshotActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * In-memory MediaStore ContentProvider used to benchmark URI-only fast-path latency
 * and verify fast image vs video stability rules without a full gallery scan.
 */
class FakeMediaStoreProvider : ContentProvider() {

    data class MediaEntry(
        val id: Long,
        val displayName: String,
        val mimeType: String,
        val sizeBytes: Long,
        val relativePath: String,
        val dateAddedSec: Long,
        val dateModifiedSec: Long,
        val isPending: Int
    )

    companion object {
        val entriesByUri = ConcurrentHashMap<String, MediaEntry>()
        val singleUriQueryCount = AtomicInteger(0)
        val galleryQueryCount = AtomicInteger(0)

        fun reset() {
            entriesByUri.clear()
            singleUriQueryCount.set(0)
            galleryQueryCount.set(0)
        }
    }

    override fun onCreate(): Boolean = true

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor {
        val cols = projection ?: arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.IS_PENDING
        )
        val cursor = MatrixCursor(cols)
        val exact = entriesByUri[uri.toString()]
        if (exact != null) {
            singleUriQueryCount.incrementAndGet()
            cursor.addRow(buildRow(cols, exact))
        } else {
            galleryQueryCount.incrementAndGet()
            entriesByUri.values.forEach { entry ->
                cursor.addRow(buildRow(cols, entry))
            }
        }
        return cursor
    }

    private fun buildRow(cols: Array<out String>, e: MediaEntry): Array<Any?> {
        return Array(cols.size) { i ->
            when (cols[i]) {
                MediaStore.MediaColumns._ID -> e.id
                MediaStore.MediaColumns.DISPLAY_NAME -> e.displayName
                MediaStore.MediaColumns.MIME_TYPE -> e.mimeType
                MediaStore.MediaColumns.SIZE -> e.sizeBytes
                MediaStore.MediaColumns.DATE_ADDED -> e.dateAddedSec
                MediaStore.MediaColumns.DATE_MODIFIED -> e.dateModifiedSec
                MediaStore.MediaColumns.RELATIVE_PATH -> e.relativePath
                MediaStore.MediaColumns.DATE_TAKEN -> e.dateAddedSec * 1000L
                MediaStore.MediaColumns.IS_PENDING -> e.isPending
                else -> null
            }
        }
    }

    override fun getType(uri: Uri): String? = entriesByUri[uri.toString()]?.mimeType
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScreenshotLatencyAndCropModeTest {

    private lateinit var context: Context
    private lateinit var prefs: StanPreferences
    private lateinit var db: StanDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        FakeMediaStoreProvider.reset()
        StanScanRunner.clearLatencyTrackingForTests()
        Robolectric.setupContentProvider(FakeMediaStoreProvider::class.java, MediaStore.AUTHORITY)

        prefs = StanPreferences(context)
        prefs.setMonitoringEnabled(true)
        prefs.setPauseUntil(0L)
        prefs.setDefaultRetentionRule(StanPreferences.DEFAULT_RULE_ASK)
        prefs.setAfterSavingCropMode(AfterSavingCropMode.KEEP)
        prefs.setNotificationsEnabled(false)
        prefs.setLastScanTimestamp(System.currentTimeMillis() - 60_000L)

        db = StanDatabase.getDatabase(context)
    }

    @After
    fun tearDown() {
        runBlocking(Dispatchers.IO) {
            db.clearAllTables()
        }
        FakeMediaStoreProvider.reset()
        StanScanRunner.clearLatencyTrackingForTests()
    }

    @Test
    fun benchmark20ScreenshotsUriOnlyFastPathAndNoDuplicates() = runTest {
        val nowSec = System.currentTimeMillis() / 1000L
        val verifiedTimes = mutableListOf<Long>()
        val dbInsertedTimes = mutableListOf<Long>()
        val overlayShownTimes = mutableListOf<Long>()
        val insertedRecords = mutableListOf<ScreenshotRecord>()

        for (i in 1..20) {
            val id = 1000L + i
            val uri = Uri.parse("content://media/external/images/media/$id")
            FakeMediaStoreProvider.entriesByUri[uri.toString()] = FakeMediaStoreProvider.MediaEntry(
                id = id,
                displayName = "Screenshot_20261220_1200${i.toString().padStart(2, '0')}.png",
                mimeType = "image/png",
                sizeBytes = 250_000L + i * 1024L,
                relativePath = "Pictures/Screenshots/",
                dateAddedSec = nowSec,
                dateModifiedSec = nowSec,
                isPending = 0
            )

            val startWallNs = System.nanoTime()
            val onChangeMs = SystemClock.elapsedRealtime()
            StanScanRunner.recordOnChange(uri, onChangeMs)
            val found = StanScanRunner.runScan(context, isManualScan = false, targetUris = listOf(uri))
            assertEquals("Expected exactly 1 new record for screenshot #$i", 1, found.size)

            val rec = found.first()
            insertedRecords.add(rec)
            val totalWallMs = (System.nanoTime() - startWallNs) / 1_000_000.0
            val overlayMs = StanScanRunner.markOverlayShown(rec.id, SystemClock.elapsedRealtime())
            val sample = StanScanRunner.getLastLatencySample(rec.id)
            assertNotNull("Expected latency sample for screenshot #$i", sample)

            verifiedTimes.add(sample!!.fileVerifiedMs)
            dbInsertedTimes.add(sample.dbInsertedMs)
            overlayShownTimes.add(totalWallMs.toLong())

            // Re-firing onChange for the same URI must never duplicate the record.
            val dup = StanScanRunner.runScan(context, isManualScan = false, targetUris = listOf(uri))
            assertTrue("Duplicate URI must not create a second record", dup.isEmpty())
        }

        val sortedVerified = verifiedTimes.sorted()
        val sortedDb = dbInsertedTimes.sorted()
        val sortedTotal = overlayShownTimes.sorted()
        val medianIdx = sortedTotal.size / 2

        println(
            "LATENCY_BENCHMARK_20 " +
                "totalWall(median=${sortedTotal[medianIdx]}ms, worst=${sortedTotal.last()}ms) " +
                "verifiedStep(median=${sortedVerified[medianIdx]}ms, worst=${sortedVerified.last()}ms) " +
                "dbInsertedStep(median=${sortedDb[medianIdx]}ms, worst=${sortedDb.last()}ms) " +
                "galleryQueries=${FakeMediaStoreProvider.galleryQueryCount.get()} " +
                "singleUriQueries=${FakeMediaStoreProvider.singleUriQueryCount.get()}"
        )

        assertEquals(
            "URI-only fast path must never run a full gallery scan",
            0,
            FakeMediaStoreProvider.galleryQueryCount.get()
        )
        assertTrue(
            "Median latency must be under 300ms (was ${sortedTotal[medianIdx]}ms)",
            sortedTotal[medianIdx] < 300L
        )
        assertTrue(
            "Worst-case latency should be under 300ms (was ${sortedTotal.last()}ms)",
            sortedTotal.last() < 300L
        )
        assertEquals(20, insertedRecords.size)
        assertEquals(0L, StanScanRunner.DEFAULT_COALESCE_DELAY_MS)
        assertTrue(StanScanRunner.IMAGE_RETRY_DELAY_MS in 50L..100L)
        assertEquals(10, StanScanRunner.IMAGE_MAX_RETRIES)
    }

    @Test
    fun fastImageStabilityPassesImmediatelyWithoutDoubleSizeMatchWhileVideoRequiresMatch() {
        val nowSec = System.currentTimeMillis() / 1000L
        val imgUri = Uri.parse("content://media/external/images/media/2001")
        FakeMediaStoreProvider.entriesByUri[imgUri.toString()] = FakeMediaStoreProvider.MediaEntry(
            id = 2001L,
            displayName = "Screenshot_fast.png",
            mimeType = "image/png",
            sizeBytes = 512_000L,
            relativePath = "Pictures/Screenshots/",
            dateAddedSec = nowSec,
            dateModifiedSec = nowSec,
            isPending = 0
        )

        // Screenshot passes even when currentSize (512_000) != initialSize (100_000)
        val imgFast = ScreenshotDetector.verifyStability(
            context = context,
            uri = imgUri,
            initialSize = 100_000L,
            fastImageCheck = true
        )
        assertTrue(imgFast.exists)
        assertFalse(imgFast.isPending)
        assertTrue(imgFast.isStable)

        // Unfinished pending image is NOT stable
        val pendingImgUri = Uri.parse("content://media/external/images/media/2002")
        FakeMediaStoreProvider.entriesByUri[pendingImgUri.toString()] = FakeMediaStoreProvider.MediaEntry(
            id = 2002L,
            displayName = "Screenshot_pending.png",
            mimeType = "image/png",
            sizeBytes = 512_000L,
            relativePath = "Pictures/Screenshots/",
            dateAddedSec = nowSec,
            dateModifiedSec = nowSec,
            isPending = 1
        )
        val pendingRes = ScreenshotDetector.verifyStability(
            context = context,
            uri = pendingImgUri,
            initialSize = 512_000L,
            fastImageCheck = true
        )
        assertTrue(pendingRes.exists)
        assertTrue(pendingRes.isPending)
        assertFalse(pendingRes.isStable)

        // Zero-byte image is NOT stable
        val zeroImgUri = Uri.parse("content://media/external/images/media/2003")
        FakeMediaStoreProvider.entriesByUri[zeroImgUri.toString()] = FakeMediaStoreProvider.MediaEntry(
            id = 2003L,
            displayName = "Screenshot_zero.png",
            mimeType = "image/png",
            sizeBytes = 0L,
            relativePath = "Pictures/Screenshots/",
            dateAddedSec = nowSec,
            dateModifiedSec = nowSec,
            isPending = 0
        )
        assertFalse(
            ScreenshotDetector.verifyStability(context, zeroImgUri, 0L, fastImageCheck = true).isStable
        )

        // Video (fastImageCheck = false) still requires size match
        val vidUri = Uri.parse("content://media/external/video/media/3001")
        FakeMediaStoreProvider.entriesByUri[vidUri.toString()] = FakeMediaStoreProvider.MediaEntry(
            id = 3001L,
            displayName = "ScreenRecording_test.mp4",
            mimeType = "video/mp4",
            sizeBytes = 4_000_000L,
            relativePath = "Movies/Screen recordings/",
            dateAddedSec = nowSec,
            dateModifiedSec = nowSec,
            isPending = 0
        )
        assertFalse(
            ScreenshotDetector.verifyStability(context, vidUri, 2_000_000L, fastImageCheck = false).isStable
        )
        assertTrue(
            ScreenshotDetector.verifyStability(context, vidUri, 4_000_000L, fastImageCheck = false).isStable
        )
    }

    @Test
    fun afterSavingCropModePreferencesAndButtonLabels() {
        assertEquals(AfterSavingCropMode.KEEP, prefs.getAfterSavingCropMode())
        assertEquals("SAVE CROP · DELETE ORIGINAL", AfterSavingCropMode.KEEP.saveButtonLabel)
        assertEquals("SAVE CROP · CHOOSE TIMER", AfterSavingCropMode.ASK_FOR_TIMER.saveButtonLabel)
        assertEquals("SAVE CROP · AUTO TIMER", AfterSavingCropMode.DEFAULT_TIMER.saveButtonLabel)

        prefs.setAfterSavingCropMode(AfterSavingCropMode.ASK_FOR_TIMER)
        assertEquals(AfterSavingCropMode.ASK_FOR_TIMER, prefs.getAfterSavingCropMode())
        assertEquals(AfterSavingCropMode.ASK_FOR_TIMER, prefs.afterSavingCropModeFlow.value)

        prefs.setAfterSavingCropMode(AfterSavingCropMode.DEFAULT_TIMER)
        assertEquals(AfterSavingCropMode.DEFAULT_TIMER, prefs.getAfterSavingCropMode())
        assertEquals(AfterSavingCropMode.DEFAULT_TIMER, prefs.afterSavingCropModeFlow.value)
    }

    @Test
    fun resolveCroppedCopyRetentionCoversAllThreeOptions() {
        val now = 1_700_000_000_000L

        // (a) Keep it permanently
        val (keepStatus, keepRet, keepAt) = CropSaveManager.resolveCroppedCopyRetention(
            nowMs = now,
            afterSavingMode = AfterSavingCropMode.KEEP,
            defaultRetentionRule = StanPreferences.DEFAULT_RULE_1_HOUR,
            targetPreset = null
        )
        assertEquals(ScreenshotStatus.KEEP, keepStatus)
        assertEquals(RetentionType.KEEP.name, keepRet)
        assertNull(keepAt)

        // (b) Ask me for a timer -> WAITING_FOR_USER with NULL scheduledDeletionAt (never auto-deletes)
        val (askStatus, askRet, askAt) = CropSaveManager.resolveCroppedCopyRetention(
            nowMs = now,
            afterSavingMode = AfterSavingCropMode.ASK_FOR_TIMER,
            defaultRetentionRule = StanPreferences.DEFAULT_RULE_10_MIN,
            targetPreset = null
        )
        assertEquals(ScreenshotStatus.WAITING_FOR_USER, askStatus)
        assertEquals(RetentionType.NONE.name, askRet)
        assertNull(askAt)

        // (c) Use default timer automatically (1 hour)
        val (defStatus, defRet, defAt) = CropSaveManager.resolveCroppedCopyRetention(
            nowMs = now,
            afterSavingMode = AfterSavingCropMode.DEFAULT_TIMER,
            defaultRetentionRule = StanPreferences.DEFAULT_RULE_1_HOUR,
            targetPreset = null
        )
        assertEquals(ScreenshotStatus.SCHEDULED, defStatus)
        assertEquals(RetentionType.ONE_HOUR.name, defRet)
        assertEquals(now + 3_600_000L, defAt)

        // (c) Default timer = ASK_EVERY_TIME safely falls back to WAITING_FOR_USER with no auto-delete
        val (defAskStatus, _, defAskAt) = CropSaveManager.resolveCroppedCopyRetention(
            nowMs = now,
            afterSavingMode = AfterSavingCropMode.DEFAULT_TIMER,
            defaultRetentionRule = StanPreferences.DEFAULT_RULE_ASK,
            targetPreset = null
        )
        assertEquals(ScreenshotStatus.WAITING_FOR_USER, defAskStatus)
        assertNull(defAskAt)
    }

    @Test
    fun failedCropSaveLeavesOriginalUntouched() = runTest {
        val dao = db.screenshotDao()
        val now = System.currentTimeMillis()
        val origId = dao.insert(
            ScreenshotRecord(
                mediaStoreUri = "content://media/external/images/media/nonexistent_99999",
                displayName = "Screenshot_original.png",
                mimeType = "image/png",
                sizeBytes = 123_456L,
                status = ScreenshotStatus.WAITING_FOR_USER,
                retentionType = RetentionType.NONE.name,
                scheduledDeletionAt = now + 86_400_000L,
                isLiveDetection = true
            )
        )
        val original = dao.getById(origId)!!

        val result = CropSaveManager.saveCroppedCopy(
            context = context,
            original = original,
            cropRect = CropRectNorm(0.1f, 0.1f, 0.9f, 0.9f),
            rotationDegrees = 0,
            targetPreset = null,
            afterSavingMode = AfterSavingCropMode.KEEP
        )
        assertTrue(result is CropSaveResult.Failure)

        val after = dao.getById(origId)!!
        assertEquals(ScreenshotStatus.WAITING_FOR_USER, after.status)
        assertEquals(RetentionType.NONE.name, after.retentionType)
        assertEquals(original.scheduledDeletionAt, after.scheduledDeletionAt)
    }

    @Test
    fun secondPopupForCroppedCopyHasNoEditButtonAndDismissKeepsIt() = runTest {
        val dao = db.screenshotDao()
        val croppedId = dao.insert(
            ScreenshotRecord(
                mediaStoreUri = "content://media/external/images/media/cropped_42",
                displayName = "Screenshot_cropped_42.png",
                mimeType = "image/png",
                sizeBytes = 90_000L,
                status = ScreenshotStatus.WAITING_FOR_USER,
                retentionType = RetentionType.NONE.name,
                scheduledDeletionAt = null,
                createdByStan = true,
                isLiveDetection = false
            )
        )
        val croppedRecord = dao.getById(croppedId)!!

        // No Edit button on the second pop-up (prevents edit loops)
        assertFalse(canOfferEditInPopup(croppedRecord, croppedRecord.isLiveDetection))
        assertFalse(
            EditScreenshotActivity.openFromLivePopup(
                context = context,
                record = croppedRecord,
                allowEdit = true,
                isOverlay = true
            )
        )

        // Dismissing with X on a createdByStan record applies KEEP so it is never auto-deleted
        NotificationActionReceiver.applyRetentionDecision(
            context = context,
            recordId = croppedId,
            retention = RetentionType.KEEP
        )
        val kept = dao.getById(croppedId)!!
        assertEquals(ScreenshotStatus.KEEP, kept.status)
        assertEquals(RetentionType.KEEP.name, kept.retentionType)
        assertNull(kept.scheduledDeletionAt)
    }
}
