package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.RetentionType
import com.example.data.StanPreferences
import com.example.detection.ScreenshotDetector
import com.example.ui.components.CountdownHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StanCoreUnitTest {

    @Test
    fun testScreenshotDetection_validScreenshots() {
        // Pixel stock path & naming
        assertTrue(
            ScreenshotDetector.isScreenshot(
                displayName = "Screenshot_20260919-231500.png",
                relativePath = "Pictures/Screenshots/",
                mimeType = "image/png"
            )
        )

        // Samsung DCIM path
        assertTrue(
            ScreenshotDetector.isScreenshot(
                displayName = "Screenshot_20260919_120000.jpg",
                relativePath = "DCIM/Screenshots/",
                mimeType = "image/jpeg"
            )
        )

        // ScreenCapture directory
        assertTrue(
            ScreenshotDetector.isScreenshot(
                displayName = "ScreenCapture_12345.png",
                relativePath = "DCIM/ScreenCapture/",
                mimeType = "image/png"
            )
        )

        // Xiaomi / MIUI screenshot name in unknown folder
        assertTrue(
            ScreenshotDetector.isScreenshot(
                displayName = "Screenshot_2026-09-19-14-30-00-123_com.example.app.jpg",
                relativePath = "Pictures/",
                mimeType = "image/jpeg"
            )
        )

        // Capitalized SCREENSHOT
        assertTrue(
            ScreenshotDetector.isScreenshot(
                displayName = "SCREENSHOT_2026.PNG",
                relativePath = "DCIM/Captures/",
                mimeType = "image/png"
            )
        )
    }

    @Test
    fun testScreenshotDetection_cameraPhotoRejection() {
        // Pixel camera photo
        assertFalse(
            ScreenshotDetector.isScreenshot(
                displayName = "PXL_20260919_120000.jpg",
                relativePath = "DCIM/Camera/",
                mimeType = "image/jpeg"
            )
        )

        // Samsung camera photo
        assertFalse(
            ScreenshotDetector.isScreenshot(
                displayName = "IMG_20260919_120000.jpg",
                relativePath = "DCIM/Camera/",
                mimeType = "image/jpeg"
            )
        )

        // Sony / DSLR camera photo
        assertFalse(
            ScreenshotDetector.isScreenshot(
                displayName = "DSC_0042.JPG",
                relativePath = "DCIM/Camera/",
                mimeType = "image/jpeg"
            )
        )
    }

    @Test
    fun testScreenshotDetection_otherNonScreenshots() {
        // WhatsApp image
        assertFalse(
            ScreenshotDetector.isScreenshot(
                displayName = "IMG-20260919-WA0001.jpg",
                relativePath = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/",
                mimeType = "image/jpeg"
            )
        )

        // Downloaded meme
        assertFalse(
            ScreenshotDetector.isScreenshot(
                displayName = "funny_cat_meme.png",
                relativePath = "Download/",
                mimeType = "image/png"
            )
        )

        // Non-image file
        assertFalse(
            ScreenshotDetector.isScreenshot(
                displayName = "Screenshot_notes.pdf",
                relativePath = "Pictures/Screenshots/",
                mimeType = "application/pdf"
            )
        )
    }

    @Test
    fun testRetentionCalculations() {
        assertEquals(10 * 60 * 1000L, RetentionType.TEN_MIN.durationMs)
        assertEquals(60 * 60 * 1000L, RetentionType.ONE_HOUR.durationMs)
        assertEquals(3 * 24 * 60 * 60 * 1000L, RetentionType.THREE_DAYS.durationMs)
        assertEquals(14 * 24 * 60 * 60 * 1000L, RetentionType.FOURTEEN_DAYS.durationMs)
        assertEquals(30 * 24 * 60 * 60 * 1000L, RetentionType.THIRTY_DAYS.durationMs)
        assertNull(RetentionType.KEEP.durationMs)
        assertNull(RetentionType.SKIP.durationMs)
        assertNull(RetentionType.NONE.durationMs)

        assertEquals(RetentionType.TEN_MIN, RetentionType.fromString("TEN_MIN"))
        assertEquals(RetentionType.ONE_HOUR, RetentionType.fromString("one_hour"))
        assertEquals(RetentionType.THIRTY_DAYS, RetentionType.fromString("30_days"))
        assertEquals(RetentionType.THIRTY_DAYS, RetentionType.fromString("THIRTY_DAYS"))
        assertEquals(RetentionType.KEEP, RetentionType.fromString("KEEP"))
        assertEquals(RetentionType.NONE, RetentionType.fromString("invalid_value"))
    }

    @Test
    fun testCountdownFormatting() {
        val now = 1700000000000L

        // Expired
        assertEquals("Expiring now", CountdownHelper.formatCountdown(now - 5000L, now))

        // Seconds
        assertEquals("45s", CountdownHelper.formatCountdown(now + 45000L, now))

        // 9m 42s
        val nineMin42Sec = now + (9 * 60 * 1000L) + (42 * 1000L)
        assertEquals("9m 42s", CountdownHelper.formatCountdown(nineMin42Sec, now))

        // 2h 15m
        val twoHours15Min = now + (2 * 3600 * 1000L) + (15 * 60 * 1000L)
        assertEquals("2h 15m", CountdownHelper.formatCountdown(twoHours15Min, now))

        // 5h
        val fiveHours = now + (5 * 3600 * 1000L)
        assertEquals("5h", CountdownHelper.formatCountdown(fiveHours, now))

        // 2d 6h
        val twoDays6Hours = now + (2 * 86400 * 1000L) + (6 * 3600 * 1000L)
        assertEquals("2d 6h", CountdownHelper.formatCountdown(twoDays6Hours, now))

        // 13d
        val thirteenDays = now + (13 * 86400 * 1000L) + (4 * 3600 * 1000L)
        assertEquals("13d", CountdownHelper.formatCountdown(thirteenDays, now))
    }

    @Test
    fun testPreferencesHandling() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = StanPreferences(context)

        // Monitoring toggle
        prefs.setMonitoringEnabled(false)
        assertFalse(prefs.isMonitoringEnabled())
        prefs.setMonitoringEnabled(true)
        assertTrue(prefs.isMonitoringEnabled())

        // Default retention rule
        prefs.setDefaultRetentionRule(StanPreferences.DEFAULT_RULE_1_HOUR)
        assertEquals(StanPreferences.DEFAULT_RULE_1_HOUR, prefs.getDefaultRetentionRule())

        prefs.setDefaultRetentionRule(StanPreferences.DEFAULT_RULE_30_DAYS)
        assertEquals(StanPreferences.DEFAULT_RULE_30_DAYS, prefs.getDefaultRetentionRule())

        prefs.setDefaultRetentionRule("custom_1814400000")
        assertEquals("custom_1814400000", prefs.getDefaultRetentionRule())

        // Pause mechanism
        prefs.setPauseUntil(System.currentTimeMillis() + 60000L)
        assertTrue(prefs.isPaused())
        prefs.setPauseUntil(0L)
        assertFalse(prefs.isPaused())

        // Onboarding status
        prefs.setOnboardingCompleted(true)
        assertTrue(prefs.isOnboardingCompleted())
    }

    @Test
    fun testDecisionQueueManager_repeatedScreenshots() {
        val queue = com.example.ui.DecisionQueueManager
        queue.clearQueue()
        assertFalse(queue.hasPending())
        assertEquals(0, queue.queueCountFlow.value)
        assertNull(queue.activeRecordIdFlow.value)

        // 1. First screenshot detected
        queue.presentScreenshot(101L)
        assertTrue(queue.hasPending())
        assertEquals(101L, queue.activeRecordIdFlow.value)
        assertEquals(1, queue.queueCountFlow.value)

        // 2. Repeated screenshot detected while first is still active
        // The newly detected screenshot MUST become active immediately!
        queue.presentScreenshot(102L)
        assertEquals(102L, queue.activeRecordIdFlow.value)
        assertEquals(2, queue.queueCountFlow.value)

        // 3. Third repeated screenshot
        queue.presentScreenshot(103L)
        assertEquals(103L, queue.activeRecordIdFlow.value)
        assertEquals(3, queue.queueCountFlow.value)

        // 4. Decision applied to active (103L) -> advances to previous queued
        queue.advanceQueue()
        assertEquals(101L, queue.activeRecordIdFlow.value)
        assertEquals(2, queue.queueCountFlow.value)

        queue.advanceQueue()
        assertEquals(102L, queue.activeRecordIdFlow.value)
        assertEquals(1, queue.queueCountFlow.value)

        queue.advanceQueue()
        assertNull(queue.activeRecordIdFlow.value)
        assertEquals(0, queue.queueCountFlow.value)
        assertFalse(queue.hasPending())

        queue.clearQueue()
    }
}
