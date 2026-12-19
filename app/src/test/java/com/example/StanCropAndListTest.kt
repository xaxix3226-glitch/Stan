package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.data.canOfferEditInPopup
import com.example.ui.CaptureListGroup
import com.example.ui.CropRectNorm
import com.example.ui.CropSaveManager
import com.example.ui.CropSaveResult
import com.example.ui.EditScreenshotActivity
import com.example.ui.OriginalBackup
import com.example.ui.components.formatVideoDuration
import com.example.ui.components.pixelateBitmap
import com.example.ui.screens.filterRecordsForGroup
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StanCropAndListTest {

    private lateinit var context: Context
    private lateinit var db: StanDatabase

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, StanDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun testHasImageChanged() {
        assertFalse(CropSaveManager.hasImageChanged(CropRectNorm.FULL, 0))
        assertFalse(CropSaveManager.hasImageChanged(CropRectNorm.FULL, 360))
        assertTrue(CropSaveManager.hasImageChanged(CropRectNorm.FULL, 90))
        assertTrue(CropSaveManager.hasImageChanged(CropRectNorm(0.1f, 0f, 1f, 1f), 0))
    }

    @Test
    fun testFitAspectRectSquareOnPortrait() {
        // Portrait image 1:2 (imageAspect = 0.5) with 1:1 target -> full width, half height centered
        val rect = CropSaveManager.fitAspectRect(imageAspect = 0.5f, targetAspect = 1f)
        assertEquals(0f, rect.left, 0.01f)
        assertEquals(1f, rect.right, 0.01f)
        assertEquals(0.25f, rect.top, 0.01f)
        assertEquals(0.75f, rect.bottom, 0.01f)
    }

    @Test
    fun testResolveOutputFormatAndDisplayName() {
        val png = CropSaveManager.resolveOutputFormat("image/png", "Screenshot_1.png")
        assertEquals("png", png.extension)
        assertEquals("image/png", png.mimeType)

        val jpg = CropSaveManager.resolveOutputFormat("image/jpeg", "shot.jpg")
        assertEquals("jpg", jpg.extension)
        assertEquals("image/jpeg", jpg.mimeType)

        val name = CropSaveManager.buildCroppedDisplayName("Screenshot_123.png", "png", 999L)
        assertEquals("Screenshot_123_cropped_999.png", name)
    }

    @Test
    fun testFilterRecordsForGroupAndSoonestFirstSorting() {
        val now = 1_000_000_000L
        val soon = ScreenshotRecord(
            id = 1,
            mediaStoreUri = "content://media/external/images/media/1",
            displayName = "soon.png",
            mimeType = "image/png",
            status = ScreenshotStatus.SCHEDULED,
            retentionType = RetentionType.ONE_HOUR.name,
            scheduledDeletionAt = now + 30 * 60_000L
        )
        val later = ScreenshotRecord(
            id = 2,
            mediaStoreUri = "content://media/external/video/media/2",
            displayName = "rec.mp4",
            mimeType = "video/mp4",
            status = ScreenshotStatus.SCHEDULED,
            retentionType = RetentionType.THREE_DAYS.name,
            scheduledDeletionAt = now + 48 * 3_600_000L
        )
        val kept = ScreenshotRecord(
            id = 3,
            mediaStoreUri = "content://media/external/images/media/3",
            displayName = "kept.png",
            mimeType = "image/png",
            status = ScreenshotStatus.KEEP,
            retentionType = RetentionType.KEEP.name,
            createdByStan = true
        )
        val deleted = ScreenshotRecord(
            id = 4,
            mediaStoreUri = "content://media/external/images/media/4",
            displayName = "gone.png",
            mimeType = "image/png",
            status = ScreenshotStatus.DELETED,
            deletedAt = now - 5_000L
        )

        val all = listOf(later, kept, deleted, soon)

        val scheduled = filterRecordsForGroup(all, CaptureListGroup.SCHEDULED, now)
        assertEquals(listOf(1L, 2L), scheduled.map { it.id })

        val expiring = filterRecordsForGroup(all, CaptureListGroup.EXPIRING_SOON, now)
        assertEquals(listOf(1L), expiring.map { it.id })

        val keptList = filterRecordsForGroup(all, CaptureListGroup.KEPT, now)
        assertEquals(listOf(3L), keptList.map { it.id })
        assertTrue(keptList.first().createdByStan)

        val cleaned = filterRecordsForGroup(all, CaptureListGroup.CLEANED, now)
        assertEquals(listOf(4L), cleaned.map { it.id })
    }

    @Test
    fun testCreatedByStanPersistedInRoom() = runTest {
        val dao = db.screenshotDao()
        val id = dao.insert(
            ScreenshotRecord(
                mediaStoreUri = "content://media/external/images/media/500",
                displayName = "shot_cropped.png",
                mimeType = "image/png",
                status = ScreenshotStatus.KEEP,
                retentionType = RetentionType.KEEP.name,
                createdByStan = true
            )
        )
        val loaded = dao.getById(id)
        assertTrue(loaded?.createdByStan == true)
        assertEquals(ScreenshotStatus.KEEP, loaded?.status)
        assertNull(loaded?.scheduledDeletionAt)
    }

    @Test
    fun testVideoDurationFormattingAndPixelation() {
        assertEquals("0:24", formatVideoDuration(24_000L))
        assertEquals("2:05", formatVideoDuration(125_000L))
        assertEquals("1:02:03", formatVideoDuration(3_723_000L))

        val src = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
        val pixelated = pixelateBitmap(src)
        assertEquals(12, pixelated.width)
        assertEquals(12, pixelated.height)
        src.recycle()
        pixelated.recycle()
    }

    @Test
    fun testVideoRecordHasNoEditEvenWithImageFilename() {
        // Decided strictly from MediaStore media type (mimeType / URI), NOT filename
        val disguisedVideo = ScreenshotRecord(
            id = 10,
            mediaStoreUri = "content://media/external/video/media/10",
            displayName = "looks_like_shot.png",
            mimeType = "video/mp4",
            status = ScreenshotStatus.WAITING_FOR_USER,
            isLiveDetection = true
        )
        assertFalse(canOfferEditInPopup(disguisedVideo, isLiveDetection = true))
        assertFalse(
            EditScreenshotActivity.openFromLivePopup(
                context = context,
                record = disguisedVideo,
                allowEdit = true,
                isOverlay = false
            )
        )
        assertEquals(-1L, StanPreferences(context).getPendingEditRecordId())
    }

    @Test
    fun testScannedOrBacklogRecordHasNoEdit() {
        val scannedShot = ScreenshotRecord(
            id = 11,
            mediaStoreUri = "content://media/external/images/media/11",
            displayName = "old_screenshot.png",
            mimeType = "image/png",
            status = ScreenshotStatus.WAITING_FOR_USER,
            isLiveDetection = false
        )
        assertFalse(canOfferEditInPopup(scannedShot, isLiveDetection = false))
        assertFalse(
            EditScreenshotActivity.openFromLivePopup(
                context = context,
                record = scannedShot,
                allowEdit = true,
                isOverlay = false
            )
        )
        assertFalse(
            EditScreenshotActivity.openFromLivePopup(
                context = context,
                record = scannedShot.copy(isLiveDetection = true),
                allowEdit = false,
                isOverlay = false
            )
        )
        // Non-waiting status must also be blocked
        val scheduledShot = scannedShot.copy(
            status = ScreenshotStatus.SCHEDULED,
            isLiveDetection = true
        )
        assertFalse(canOfferEditInPopup(scheduledShot, isLiveDetection = true))
    }

    @Test
    fun testLiveScreenshotHasEdit() {
        val liveShot = ScreenshotRecord(
            id = 12,
            mediaStoreUri = "content://media/external/images/media/12",
            displayName = "Screenshot_live.png",
            mimeType = "image/png",
            status = ScreenshotStatus.WAITING_FOR_USER,
            isLiveDetection = true
        )
        assertTrue(canOfferEditInPopup(liveShot, isLiveDetection = true))
        val launched = EditScreenshotActivity.openFromLivePopup(
            context = context,
            record = liveShot,
            allowEdit = true,
            isOverlay = false
        )
        assertTrue(launched)
        assertEquals(12L, StanPreferences(context).getPendingEditRecordId())
        StanPreferences(context).clearPendingEditRecordId()
    }

    @Test
    fun testFailedCropSaveDoesNotDeleteOrModifyOriginal() = runTest {
        val realDb = StanDatabase.getDatabase(context)
        val dao = realDb.screenshotDao()
        val origId = dao.insert(
            ScreenshotRecord(
                mediaStoreUri = "content://media/external/images/media/nonexistent_9999",
                displayName = "missing_source.png",
                mimeType = "image/png",
                status = ScreenshotStatus.WAITING_FOR_USER,
                retentionType = RetentionType.NONE.name,
                isLiveDetection = true
            )
        )
        val original = dao.getById(origId)!!
        val result = CropSaveManager.saveCroppedCopy(
            context = context,
            original = original,
            cropRect = CropRectNorm(0.1f, 0.1f, 0.9f, 0.9f),
            rotationDegrees = 0,
            targetPreset = null
        )
        assertTrue(result is CropSaveResult.Failure)

        val after = dao.getById(origId)!!
        assertEquals(ScreenshotStatus.WAITING_FOR_USER, after.status)
        assertEquals(RetentionType.NONE.name, after.retentionType)
        assertNull(after.scheduledDeletionAt)
        dao.deleteById(origId)
    }

    @Test
    fun testUndoRestoresOriginalAndRemovesCroppedCopy() = runTest {
        val realDb = StanDatabase.getDatabase(context)
        val dao = realDb.screenshotDao()
        val origId = dao.insert(
            ScreenshotRecord(
                mediaStoreUri = "content://media/external/images/media/orig_undo_test",
                displayName = "orig_undo.png",
                mimeType = "image/png",
                status = ScreenshotStatus.SCHEDULED,
                retentionType = "CROP_REPLACED",
                scheduledDeletionAt = System.currentTimeMillis() + 10_000L,
                isLiveDetection = true
            )
        )
        val croppedId = dao.insert(
            ScreenshotRecord(
                mediaStoreUri = "content://media/external/images/media/cropped_undo_test",
                displayName = "orig_undo_cropped.png",
                mimeType = "image/png",
                status = ScreenshotStatus.KEEP,
                retentionType = RetentionType.KEEP.name,
                createdByStan = true,
                isLiveDetection = false
            )
        )
        val backup = OriginalBackup(
            id = origId,
            previousStatus = ScreenshotStatus.WAITING_FOR_USER,
            previousRetentionType = RetentionType.NONE.name,
            previousScheduledDeletionAt = null,
            previousFailureReason = null
        )
        val croppedRecord = dao.getById(croppedId)!!

        val undone = CropSaveManager.undoCropOriginalDeletion(context, backup, croppedRecord)
        assertTrue(undone)

        val restored = dao.getById(origId)!!
        assertEquals(ScreenshotStatus.WAITING_FOR_USER, restored.status)
        assertEquals(RetentionType.NONE.name, restored.retentionType)
        assertNull(restored.scheduledDeletionAt)
        assertNull(dao.getById(croppedId))

        dao.deleteById(origId)
    }
}
