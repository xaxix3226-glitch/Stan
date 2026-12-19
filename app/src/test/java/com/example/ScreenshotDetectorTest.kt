package com.example

import com.example.data.RetentionHelper
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.isVideo
import com.example.detection.ScreenshotDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotDetectorTest {

    @Test
    fun testScreenshotDetection() {
        val isScreen = ScreenshotDetector.isScreenshot(
            displayName = "Screenshot_20261001_120000.png",
            relativePath = "Pictures/Screenshots/",
            mimeType = "image/png"
        )
        assertTrue(isScreen)

        val isScreenRecording = ScreenshotDetector.isScreenRecording(
            displayName = "Screenshot_20261001_120000.png",
            relativePath = "Pictures/Screenshots/",
            mimeType = "image/png"
        )
        assertFalse(isScreenRecording)
    }

    @Test
    fun testScreenRecordingDetection() {
        // Standard Android screen recorder
        val isRecording1 = ScreenshotDetector.isScreenRecording(
            displayName = "screen-20261001-120530.mp4",
            relativePath = "Movies/Screen records/",
            mimeType = "video/mp4"
        )
        assertTrue(isRecording1)

        // Samsung / OEM screen recorder
        val isRecording2 = ScreenshotDetector.isScreenRecording(
            displayName = "Screen_Recording_20261001_120530.mp4",
            relativePath = "DCIM/Screen records/",
            mimeType = "video/mp4"
        )
        assertTrue(isRecording2)

        // Video capture criteria
        val eval = ScreenshotDetector.evaluateMediaCriteria(
            displayName = "screen-20261001-120530.mp4",
            relativePath = "Movies/Screen records/",
            mimeType = "video/mp4"
        )
        assertTrue(eval.isScreenshot)
        assertTrue(eval.isVideo)
    }

    @Test
    fun testCameraMediaExcluded() {
        assertFalse(
            ScreenshotDetector.isScreenshot(
                displayName = "IMG_20261001_120000.jpg",
                relativePath = "DCIM/Camera/",
                mimeType = "image/jpeg"
            )
        )
        assertFalse(
            ScreenshotDetector.isScreenRecording(
                displayName = "VID_20261001_120000.mp4",
                relativePath = "DCIM/Camera/",
                mimeType = "video/mp4"
            )
        )
    }

    @Test
    fun testRecordIsVideoExtension() {
        val photoRecord = ScreenshotRecord(
            mediaStoreUri = "content://media/external/images/media/1",
            displayName = "Screenshot_1.png",
            mimeType = "image/png"
        )
        assertFalse(photoRecord.isVideo)

        val videoRecord = ScreenshotRecord(
            mediaStoreUri = "content://media/external/video/media/2",
            displayName = "screen-20261001.mp4",
            mimeType = "video/mp4"
        )
        assertTrue(videoRecord.isVideo)
    }

    @Test
    fun testRetentionHelperFormatting() {
        assertEquals("10 Minutes", RetentionHelper.formatRetentionDisplay(RetentionType.TEN_MIN.name))
        assertEquals("1 Hour", RetentionHelper.formatRetentionDisplay(RetentionType.ONE_HOUR.name))
        assertEquals("3 Days", RetentionHelper.formatRetentionDisplay(RetentionType.THREE_DAYS.name))
        assertEquals("14 Days", RetentionHelper.formatRetentionDisplay(RetentionType.FOURTEEN_DAYS.name))
        assertEquals("30 Days", RetentionHelper.formatRetentionDisplay(RetentionType.THIRTY_DAYS.name))
        assertEquals("Keep Forever", RetentionHelper.formatRetentionDisplay(RetentionType.KEEP.name))
    }

    @Test
    fun testOrdinaryVideosInRecordingsFolderExcluded() {
        assertFalse(
            ScreenshotDetector.isScreenRecording(
                displayName = "recording_20261001.mp4",
                relativePath = "Movies/Recordings/",
                mimeType = "video/mp4"
            )
        )
    }
}
