package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.data.canOfferEditInPopup
import com.example.security.PinLockManager
import com.example.security.PinUnlockTimeout
import com.example.security.PinVerifyResult
import com.example.service.NotificationActionReceiver
import com.example.ui.PopupPositionConfig
import com.example.ui.PopupPositionMath
import com.example.ui.PopupPositionPreset
import com.example.ui.PopupSizeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PinLockAndPopupPositionTest {

    private lateinit var context: Context
    private var fakeClockMs = 1_700_000_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PinLockManager.resetForTests(context)
        fakeClockMs = 1_700_000_000_000L
        PinLockManager.clockMs = { fakeClockMs }
    }

    @After
    fun tearDown() {
        PinLockManager.resetForTests(context)
        try {
            StanDatabase.getDatabase(context).clearAllTables()
        } catch (_: Exception) {
        }
    }

    @Test
    fun pinIsNeverStoredInPlaintext() {
        val secretPin = "849201"
        assertTrue(PinLockManager.setPin(context, secretPin))

        val prefs = context.getSharedPreferences(PinLockManager.PREFS_NAME, Context.MODE_PRIVATE)
        val allValues = prefs.all
        assertTrue("Expected stored PIN payload", allValues.isNotEmpty())
        allValues.forEach { (key, value) ->
            val str = value?.toString().orEmpty()
            assertFalse("Key '$key' must not contain plaintext PIN", str.contains(secretPin))
        }

        val payload = prefs.getString("pin_payload", "").orEmpty()
        assertTrue(
            "Expected hashed/encrypted envelope prefix",
            payload.startsWith("ks-gcm-v1:") || payload.startsWith("pbkdf2-v1:")
        )
    }

    @Test
    fun wrongPinAndDoublingLockoutWorkCorrectly() {
        assertTrue(PinLockManager.setPin(context, "1357"))
        PinLockManager.lock()
        assertTrue(PinLockManager.requiresUnlock(context))

        // First 4 wrong attempts decrement attemptsRemaining
        for (attempt in 1..4) {
            val res = PinLockManager.verifyPin(context, "0000")
            assertTrue(res is PinVerifyResult.WrongPin)
            assertEquals(5 - attempt, (res as PinVerifyResult.WrongPin).attemptsRemaining)
        }

        // 5th wrong attempt triggers 30s lockout
        val lock1 = PinLockManager.verifyPin(context, "0000")
        assertTrue(lock1 is PinVerifyResult.LockedOut)
        assertEquals(30_000L, (lock1 as PinVerifyResult.LockedOut).lockoutDurationMs)

        // Even correct PIN is rejected while locked out
        fakeClockMs += 10_000L
        val blocked = PinLockManager.verifyPin(context, "1357")
        assertTrue(blocked is PinVerifyResult.LockedOut)
        assertEquals(20_000L, (blocked as PinVerifyResult.LockedOut).remainingMs)

        // After 30s lockout expires, 5 more wrong attempts trigger 60s lockout (doubled)
        fakeClockMs += 20_000L
        for (attempt in 1..4) {
            val res = PinLockManager.verifyPin(context, "9999")
            assertTrue(res is PinVerifyResult.WrongPin)
        }
        val lock2 = PinLockManager.verifyPin(context, "9999")
        assertTrue(lock2 is PinVerifyResult.LockedOut)
        assertEquals(60_000L, (lock2 as PinVerifyResult.LockedOut).lockoutDurationMs)

        // After 60s expires, 5 more wrong attempts trigger 120s lockout (doubled again)
        fakeClockMs += 60_000L
        for (attempt in 1..4) {
            assertTrue(PinLockManager.verifyPin(context, "2222") is PinVerifyResult.WrongPin)
        }
        val lock3 = PinLockManager.verifyPin(context, "2222")
        assertTrue(lock3 is PinVerifyResult.LockedOut)
        assertEquals(120_000L, (lock3 as PinVerifyResult.LockedOut).lockoutDurationMs)

        // After 120s expires, correct PIN unlocks and resets escalation back to 30s
        fakeClockMs += 120_000L
        assertEquals(PinVerifyResult.Success, PinLockManager.verifyPin(context, "1357"))
        assertFalse(PinLockManager.requiresUnlock(context))

        PinLockManager.lock()
        repeat(4) { PinLockManager.verifyPin(context, "0000") }
        val resetLock = PinLockManager.verifyPin(context, "0000")
        assertTrue(resetLock is PinVerifyResult.LockedOut)
        assertEquals(30_000L, (resetLock as PinVerifyResult.LockedOut).lockoutDurationMs)
    }

    @Test
    fun relockOnBackgroundScreenOffAndTimeout() {
        PinLockManager.setUnlockTimeout(context, PinUnlockTimeout.MINUTE_1)
        assertTrue(PinLockManager.setPin(context, "2468"))
        assertFalse(PinLockManager.requiresUnlock(context))

        // Background re-locks immediately
        PinLockManager.onAppBackgrounded()
        assertTrue(PinLockManager.requiresUnlock(context))

        // Unlock again -> screen off re-locks immediately
        assertEquals(PinVerifyResult.Success, PinLockManager.verifyPin(context, "2468"))
        assertFalse(PinLockManager.requiresUnlock(context))
        PinLockManager.onScreenOff()
        assertTrue(PinLockManager.requiresUnlock(context))

        // 1 min timeout expiry
        assertEquals(PinVerifyResult.Success, PinLockManager.verifyPin(context, "2468"))
        fakeClockMs += 59_000L
        assertFalse(PinLockManager.requiresUnlock(context))
        fakeClockMs += 1_000L
        assertTrue(PinLockManager.requiresUnlock(context))

        // Always ask re-locks after a single action finishes
        PinLockManager.setUnlockTimeout(context, PinUnlockTimeout.ALWAYS_ASK)
        assertEquals(PinVerifyResult.Success, PinLockManager.verifyPin(context, "2468"))
        assertFalse(PinLockManager.requiresUnlock(context))
        PinLockManager.consumeSingleActionIfAlwaysAsk()
        assertTrue(PinLockManager.requiresUnlock(context))

        // Forgot-PIN reset clears PIN only when invoked after device-credential check
        PinLockManager.resetPinAfterDeviceCredentialAuth(context)
        assertFalse(PinLockManager.isPinEnabled(context))
        assertFalse(PinLockManager.requiresUnlock(context))
    }

    @Test
    fun popupDecisionStillWorksWhilePinIsLocked() {
        assertTrue(PinLockManager.setPin(context, "5555"))
        PinLockManager.lock()
        assertTrue(PinLockManager.requiresUnlock(context))

        val dao = StanDatabase.getDatabase(context).screenshotDao()
        val recordId = runBlocking(Dispatchers.IO) {
            dao.insert(
                ScreenshotRecord(
                    mediaStoreUri = "content://media/external/images/media/9001",
                    displayName = "Screenshot_locked.png",
                    mimeType = "image/png",
                    sizeBytes = 123_456L,
                    detectedAt = fakeClockMs,
                    status = ScreenshotStatus.WAITING_FOR_USER,
                    isLiveDetection = true
                )
            )
        }
        val inserted = runBlocking(Dispatchers.IO) { dao.getById(recordId) }!!
        assertTrue(canOfferEditInPopup(inserted, isLiveDetection = true))

        // Choosing a timer while locked succeeds immediately without unlocking
        runBlocking(Dispatchers.IO) {
            NotificationActionReceiver.applyRetentionDecision(
                context = context,
                recordId = recordId,
                retention = RetentionType.ONE_HOUR
            )
        }
        val updated = runBlocking(Dispatchers.IO) { dao.getById(recordId) }!!
        assertEquals(ScreenshotStatus.SCHEDULED, updated.status)
        assertEquals(RetentionType.ONE_HOUR.name, updated.retentionType)
        // PIN stays locked for previews
        assertTrue(PinLockManager.requiresUnlock(context))
    }

    @Test
    fun popupPositionPresetsAndPreviewAvoidance() {
        val w = 1080
        val h = 2400
        val topInset = 96
        val bottomInset = 64
        val cardW = 960
        val cardH = 820
        val edge = 36
        val previewClearance = 396

        val topLayout = PopupPositionMath.computeLayout(
            screenWidthPx = w,
            screenHeightPx = h,
            topInsetPx = topInset,
            bottomInsetPx = bottomInset,
            cardWidthPx = cardW,
            cardHeightPx = cardH,
            fractionX = PopupPositionPreset.TOP.fractionX,
            fractionY = PopupPositionPreset.TOP.fractionY,
            avoidSystemScreenshotPreview = true,
            screenshotPreviewClearancePx = previewClearance,
            edgeMarginPx = edge
        )
        assertEquals(topInset + edge, topLayout.topPx)
        assertEquals(edge, topLayout.windowYOffsetPx)
        assertEquals(0, topLayout.appliedPreviewAvoidancePx)

        val centerLayout = PopupPositionMath.computeLayout(
            screenWidthPx = w,
            screenHeightPx = h,
            topInsetPx = topInset,
            bottomInsetPx = bottomInset,
            cardWidthPx = cardW,
            cardHeightPx = cardH,
            fractionX = PopupPositionPreset.CENTER.fractionX,
            fractionY = PopupPositionPreset.CENTER.fractionY,
            avoidSystemScreenshotPreview = false,
            screenshotPreviewClearancePx = previewClearance,
            edgeMarginPx = edge
        )
        val expectedCenterTop = (topInset + edge) + ((h - bottomInset - edge) - (topInset + edge) - cardH) / 2
        assertEquals(expectedCenterTop, centerLayout.topPx)

        val bottomNoAvoid = PopupPositionMath.computeLayout(
            screenWidthPx = w,
            screenHeightPx = h,
            topInsetPx = topInset,
            bottomInsetPx = bottomInset,
            cardWidthPx = cardW,
            cardHeightPx = cardH,
            fractionX = PopupPositionPreset.BOTTOM.fractionX,
            fractionY = PopupPositionPreset.BOTTOM.fractionY,
            avoidSystemScreenshotPreview = false,
            screenshotPreviewClearancePx = previewClearance,
            edgeMarginPx = edge
        )
        assertEquals(h - bottomInset - edge - cardH, bottomNoAvoid.topPx)
        assertEquals(0, bottomNoAvoid.appliedPreviewAvoidancePx)

        val bottomAvoid = PopupPositionMath.computeLayout(
            screenWidthPx = w,
            screenHeightPx = h,
            topInsetPx = topInset,
            bottomInsetPx = bottomInset,
            cardWidthPx = cardW,
            cardHeightPx = cardH,
            fractionX = PopupPositionPreset.BOTTOM.fractionX,
            fractionY = PopupPositionPreset.BOTTOM.fractionY,
            avoidSystemScreenshotPreview = true,
            screenshotPreviewClearancePx = previewClearance,
            edgeMarginPx = edge
        )
        assertEquals(bottomNoAvoid.topPx - previewClearance, bottomAvoid.topPx)
        assertEquals(previewClearance, bottomAvoid.appliedPreviewAvoidancePx)
    }

    @Test
    fun popupCustomFractionRotationSmallScreenAndOverflowClamp() {
        val customFractionX = 0.25f
        val customFractionY = 0.72f

        // Portrait custom position round-trip
        val portrait = PopupPositionMath.computeLayout(
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            topInsetPx = 80,
            bottomInsetPx = 60,
            cardWidthPx = 900,
            cardHeightPx = 700,
            fractionX = customFractionX,
            fractionY = customFractionY,
            avoidSystemScreenshotPreview = false,
            screenshotPreviewClearancePx = 300,
            edgeMarginPx = 32
        )
        val (rx, ry) = PopupPositionMath.fractionsFromTopLeft(
            containerWidthPx = 1080,
            containerHeightPx = 2400,
            topInsetPx = 80,
            bottomInsetPx = 60,
            cardWidthPx = 900,
            cardHeightPx = 700,
            leftPx = portrait.leftPx.toFloat(),
            topPx = portrait.topPx.toFloat(),
            edgeMarginPx = 32
        )
        assertEquals(customFractionX, rx, 0.02f)
        assertEquals(customFractionY, ry, 0.02f)

        // Landscape rotation stays inside safe bounds
        val landscape = PopupPositionMath.computeLayout(
            screenWidthPx = 2400,
            screenHeightPx = 1080,
            topInsetPx = 48,
            bottomInsetPx = 48,
            cardWidthPx = 960,
            cardHeightPx = 780,
            fractionX = customFractionX,
            fractionY = 1.0f,
            avoidSystemScreenshotPreview = true,
            screenshotPreviewClearancePx = 320,
            edgeMarginPx = 24
        )
        assertTrue(landscape.topPx >= 48 + 24)
        assertTrue(landscape.topPx + 780 <= 1080 - 48 - 24)

        // Small screen + overflowing card (cardHeight > safeHeight) clamps to top safe edge
        val overflow = PopupPositionMath.computeLayout(
            screenWidthPx = 720,
            screenHeightPx = 960,
            topInsetPx = 64,
            bottomInsetPx = 64,
            cardWidthPx = 660,
            cardHeightPx = 1100,
            fractionX = 0.5f,
            fractionY = 0.9f,
            avoidSystemScreenshotPreview = true,
            screenshotPreviewClearancePx = 260,
            edgeMarginPx = 24
        )
        assertEquals(64 + 24, overflow.topPx)
        assertTrue(overflow.wasClampedVertically)

        // Expanding Main -> More timers slides bottom pop-up upward so it stays inside safe zone
        val expandedCard = PopupPositionMath.computeLayout(
            screenWidthPx = 1080,
            screenHeightPx = 2200,
            topInsetPx = 80,
            bottomInsetPx = 60,
            cardWidthPx = 960,
            cardHeightPx = 1050,
            fractionX = 0.5f,
            fractionY = 1.0f,
            avoidSystemScreenshotPreview = false,
            screenshotPreviewClearancePx = 0,
            edgeMarginPx = 32
        )
        assertTrue(expandedCard.topPx + 1050 <= 2200 - 60 - 32)
        assertTrue(expandedCard.topPx >= 80 + 32)
    }

    @Test
    fun popupPositionConfigPersistsInPreferences() {
        val prefs = StanPreferences(context)
        val saved = PopupPositionConfig(
            preset = PopupPositionPreset.CUSTOM,
            fractionX = 0.35f,
            fractionY = 0.62f,
            sizeMode = PopupSizeMode.COMPACT,
            avoidSystemScreenshotPreview = false
        )
        prefs.savePopupPositionConfig(saved)
        val loaded = prefs.getPopupPositionConfig()
        assertEquals(PopupPositionPreset.CUSTOM, loaded.preset)
        assertEquals(0.35f, loaded.fractionX, 0.001f)
        assertEquals(0.62f, loaded.fractionY, 0.001f)
        assertEquals(PopupSizeMode.COMPACT, loaded.sizeMode)
        assertFalse(loaded.avoidSystemScreenshotPreview)
    }
}
