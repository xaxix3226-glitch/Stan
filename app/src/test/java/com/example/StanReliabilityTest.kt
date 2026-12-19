package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import com.example.ui.DecisionQueueManager
import com.example.ui.QuickDecisionOverlayManager
import com.example.ui.components.CountdownHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StanReliabilityTest {

    @Test
    fun testStanLogger_threadSafeAndCappedAndExport() {
        StanLogger.clearLogs()
        val threads = 6
        val perThread = 60
        val pool = Executors.newFixedThreadPool(threads)
        val latch = CountDownLatch(threads)

        for (t in 0 until threads) {
            pool.execute {
                try {
                    for (i in 0 until perThread) {
                        StanLogger.i("TestTag$t", "msg-$t-$i")
                    }
                } finally {
                    latch.countDown()
                }
            }
        }

        assertTrue(latch.await(10, TimeUnit.SECONDS))
        pool.shutdown()

        assertEquals(StanLogger.MAX_LOGS, StanLogger.getLogCount())
        val recent50 = StanLogger.getRecentLogs(50)
        assertEquals(50, recent50.size)

        val exported = StanLogger.formatForExport("Stan Header")
        assertTrue(exported.contains("Stan Header"))
        assertTrue(exported.contains("=== Stan Diagnostic Log (${StanLogger.MAX_LOGS} entries) ==="))

        StanLogger.clearLogs()
        assertEquals(0, StanLogger.getLogCount())
        assertTrue(StanLogger.getRecentLogs(50).isEmpty())
    }

    @Test
    fun testDecisionQueueManager_emptyCallbackFires() {
        var emptyCallbacks = 0
        DecisionQueueManager.setOnQueueEmptyListener {
            emptyCallbacks++
        }
        try {
            DecisionQueueManager.clearQueue()
            assertEquals(1, emptyCallbacks)
            assertTrue(DecisionQueueManager.isEmpty())

            DecisionQueueManager.presentScreenshot(42L)
            assertFalse(DecisionQueueManager.isEmpty())

            DecisionQueueManager.advanceQueue()
            assertTrue(DecisionQueueManager.isEmpty())
            assertEquals(2, emptyCallbacks)
        } finally {
            DecisionQueueManager.setOnQueueEmptyListener(null)
            DecisionQueueManager.clearQueue()
        }
    }

    @Test
    fun testOverlayShowIgnoredWhenQueueEmpty() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        DecisionQueueManager.clearQueue()
        QuickDecisionOverlayManager.forceDismiss(context, "test_reset")

        QuickDecisionOverlayManager.show(context, reason = "test_empty")
        assertFalse(QuickDecisionOverlayManager.isOverlayShowing())
        assertFalse(QuickDecisionOverlayManager.isOverlayShowingFlow.value)
    }

    @Test
    fun testSharedTickerAdaptiveInterval() {
        val now = 1_700_000_000_000L
        assertTrue(CountdownHelper.isUnderOneHour(now + 10 * 60 * 1000L, now))
        assertTrue(CountdownHelper.isUnderOneHour(now + CountdownHelper.ONE_HOUR_MS, now))
        assertFalse(CountdownHelper.isUnderOneHour(now + CountdownHelper.ONE_HOUR_MS + 1000L, now))
        assertFalse(CountdownHelper.isUnderOneHour(now - 1000L, now))
        assertFalse(CountdownHelper.isUnderOneHour(null, now))

        assertEquals(CountdownHelper.FAST_TICK_MS, CountdownHelper.computeTickIntervalMs(true))
        assertEquals(CountdownHelper.SLOW_TICK_MS, CountdownHelper.computeTickIntervalMs(false))
    }

    @Test
    fun testPreferencesLastCapturePersistence() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = StanPreferences(context)
        val ts = 1_700_123_456_789L
        prefs.setLastCapture(ts, "Screenshot_test.png")
        assertEquals(ts, prefs.getLastCaptureTimestamp())
        assertEquals("Screenshot_test.png", prefs.getLastCaptureName())
    }

    @Test
    fun testEightQuickPresetSlotsAndExtraToggles() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = StanPreferences(context)
        prefs.resetPopupPresets()

        val defaults = prefs.getPopupPresets()
        assertEquals(8, defaults.size)
        assertEquals("10 MIN", defaults[0].buttonLabel)
        assertEquals("1 HOUR", defaults[1].buttonLabel)
        assertEquals("3 DAYS", defaults[2].buttonLabel)
        assertEquals("14 DAYS", defaults[3].buttonLabel)
        assertEquals("30 MIN", defaults[4].buttonLabel)
        assertEquals("6 HOURS", defaults[5].buttonLabel)
        assertEquals("7 DAYS", defaults[6].buttonLabel)
        assertEquals("30 DAYS", defaults[7].buttonLabel)
        assertEquals(4, prefs.getMainPresets().size)
        assertEquals(4, prefs.getEnabledExtraPresets().size)

        // Turning off Extra slot 6 persists and reduces enabled extras to 3; Main slots cannot be disabled.
        prefs.savePopupPreset(6, 6, com.example.data.CustomTimeUnit.HOURS, enabled = false)
        prefs.savePopupPreset(1, 15, com.example.data.CustomTimeUnit.MINUTES, enabled = false)
        assertTrue(prefs.getMainPresets().first().enabled)
        assertEquals("15 MIN", prefs.getMainPresets().first().buttonLabel)
        assertEquals(3, prefs.getEnabledExtraPresets().size)
        assertFalse(prefs.getExtraPresets().first { it.slot == 6 }.enabled)

        // Legacy 2-part serialization stays backward compatible and defaults enabled = true.
        val legacy = com.example.data.PopupPreset.deserialize(
            slot = 5,
            raw = "45_MINUTES",
            defaultAmount = 30,
            defaultUnit = com.example.data.CustomTimeUnit.MINUTES
        )
        assertEquals(45L, legacy.amount)
        assertEquals(com.example.data.CustomTimeUnit.MINUTES, legacy.unit)
        assertTrue(legacy.enabled)

        val (retType, durationMs, customKey) = legacy.resolveRetention()
        assertEquals(com.example.data.RetentionType.CUSTOM, retType)
        assertEquals(45L * 60L * 1000L, durationMs)
        assertEquals("CUSTOM_45_MINUTES", customKey)

        prefs.resetPopupPresets()
    }
}
