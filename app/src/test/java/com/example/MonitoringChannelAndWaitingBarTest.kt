package com.example

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import com.example.data.HomeWaitingItemsMode
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanPreferences
import com.example.service.MonitoringNotificationHelper
import com.example.service.MonitoringNotificationStatus
import com.example.service.ScreenshotMonitorService
import com.example.service.StanNotificationHelper
import com.example.ui.components.HomeWaitingBarLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MonitoringChannelAndWaitingBarTest {

    private lateinit var context: Context
    private lateinit var notificationManager: NotificationManager

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    }

    @Test
    fun monitoringChannelIsImportanceMinAndLegacyChannelIsDeleted() {
        // Simulate an older app version having created the legacy IMPORTANCE_LOW channel
        notificationManager.createNotificationChannel(
            NotificationChannel(
                StanNotificationHelper.LEGACY_CHANNEL_MONITORING_ID,
                "Stan Monitoring Service",
                NotificationManager.IMPORTANCE_LOW
            )
        )

        StanNotificationHelper.createNotificationChannels(context)

        // Legacy channel deleted
        assertNull(notificationManager.getNotificationChannel(StanNotificationHelper.LEGACY_CHANNEL_MONITORING_ID))

        // Dedicated new channel created with IMPORTANCE_MIN
        val channel = notificationManager.getNotificationChannel(StanNotificationHelper.CHANNEL_MONITORING_ID)
        assertEquals("Monitoring status", channel.name.toString())
        assertEquals(NotificationManager.IMPORTANCE_MIN, channel.importance)
        assertEquals(Notification.VISIBILITY_SECRET, channel.lockscreenVisibility)
        assertFalse(channel.canShowBadge())

        // Service notification has no image, no actions, VISIBILITY_SECRET, and no file names
        val notif = StanNotificationHelper.buildServiceNotification(context, isPaused = false)
        assertEquals(Notification.VISIBILITY_SECRET, notif.visibility)
        assertNull(notif.actions)
        assertNull(notif.getLargeIcon())
        assertEquals(StanNotificationHelper.CHANNEL_MONITORING_ID, notif.channelId)
    }

    @Test
    fun detectionShowsHiddenWhenChannelDisabledAndFallbackChannelIsUnaffected() {
        StanNotificationHelper.createNotificationChannels(context)
        assertEquals(
            MonitoringNotificationStatus.SHOWN,
            MonitoringNotificationHelper.getMonitoringChannelStatus(context)
        )

        // Disable ONLY the monitoring channel
        val monitoringChannel = NotificationChannel(
            StanNotificationHelper.CHANNEL_MONITORING_ID,
            "Monitoring status",
            NotificationManager.IMPORTANCE_NONE
        )
        notificationManager.createNotificationChannel(monitoringChannel)

        assertEquals(
            MonitoringNotificationStatus.HIDDEN,
            MonitoringNotificationHelper.getMonitoringChannelStatus(context)
        )

        // Pop-up fallback channel remains completely unaffected
        val decisionsChannel = notificationManager.getNotificationChannel(StanNotificationHelper.CHANNEL_DECISIONS_ID)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, decisionsChannel.importance)
        val deletionsChannel = notificationManager.getNotificationChannel(StanNotificationHelper.CHANNEL_DELETIONS_ID)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, deletionsChannel.importance)
        val digestChannel = notificationManager.getNotificationChannel(StanNotificationHelper.CHANNEL_DAILY_DIGEST_ID)
        assertEquals(NotificationManager.IMPORTANCE_LOW, digestChannel.importance)
    }

    @Test
    fun settingsIntentHasOrderedFallbacks() {
        val intents = MonitoringNotificationHelper.buildChannelSettingsIntents(context)
        assertEquals(3, intents.size)

        assertEquals(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, intents[0].action)
        assertEquals(context.packageName, intents[0].getStringExtra(Settings.EXTRA_APP_PACKAGE))
        assertEquals(
            StanNotificationHelper.CHANNEL_MONITORING_ID,
            intents[0].getStringExtra(Settings.EXTRA_CHANNEL_ID)
        )

        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, intents[1].action)
        assertEquals(context.packageName, intents[1].getStringExtra(Settings.EXTRA_APP_PACKAGE))

        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, intents[2].action)
        assertEquals("package:${context.packageName}", intents[2].dataString)
    }

    @Test
    fun serviceKeepsRunningWhenMonitoringChannelIsDisabled() {
        StanNotificationHelper.createNotificationChannels(context)
        notificationManager.createNotificationChannel(
            NotificationChannel(
                StanNotificationHelper.CHANNEL_MONITORING_ID,
                "Monitoring status",
                NotificationManager.IMPORTANCE_NONE
            )
        )
        assertEquals(
            MonitoringNotificationStatus.HIDDEN,
            MonitoringNotificationHelper.getMonitoringChannelStatus(context)
        )

        val controller = Robolectric.buildService(ScreenshotMonitorService::class.java).create()
        try {
            assertTrue(
                "Service must remain running even when monitoring channel is IMPORTANCE_NONE",
                ScreenshotMonitorService.isRunning()
            )
            assertFalse(
                "Service must not call stopSelf() because notification channel is hidden",
                shadowOf(controller.get()).isStoppedBySelf
            )
        } finally {
            controller.destroy()
        }
    }

    @Test
    fun aggressiveOemDetectionMatchesKnownManufacturers() {
        listOf("Xiaomi", "OPPO", "vivo", "HUAWEI", "samsung", "OnePlus", "realme").forEach { brand ->
            assertTrue("Expected $brand to be detected", MonitoringNotificationHelper.isAggressiveOem(brand))
        }
        assertFalse(MonitoringNotificationHelper.isAggressiveOem("Google"))
        assertFalse(MonitoringNotificationHelper.isAggressiveOem("Motorola"))
    }

    @Test
    fun waitingBarStateTransitionsAndNeverOnHomeSetting() {
        // 0 waiting items -> section completely absent
        var state = HomeWaitingBarLogic.BarState(waitingCount = 0, mode = HomeWaitingItemsMode.ONLY_WHEN_ITEMS)
        assertFalse(state.isVisible)
        assertFalse(state.isExpanded)

        // 1+ waiting items -> visible collapsed bar only
        state = state.onWaitingCountChanged(2)
        assertTrue(state.isVisible)
        assertFalse(state.isExpanded)
        assertEquals("2 waiting for your decision", HomeWaitingBarLogic.formatBarLabel(state.waitingCount))
        val pulseAfterArrival = state.pulseNonce
        assertTrue(pulseAfterArrival > 0)

        // New item arriving while collapsed pulses once more and NEVER auto-expands
        state = state.onWaitingCountChanged(3)
        assertFalse(state.isExpanded)
        assertEquals(pulseAfterArrival + 1, state.pulseNonce)

        // Tap expands, tap again collapses
        state = state.onToggleExpand()
        assertTrue(state.isExpanded)
        state = state.onToggleExpand()
        assertFalse(state.isExpanded)

        // Expand then background -> collapses automatically
        state = state.onToggleExpand()
        assertTrue(state.isExpanded)
        state = state.onAppBackgrounded()
        assertFalse(state.isExpanded)

        // "Never on Home" hides bar even when items exist
        state = state.onToggleExpand().onModeChanged(HomeWaitingItemsMode.NEVER_ON_HOME)
        assertFalse(state.isVisible)
        assertFalse(state.isExpanded)

        // Switching back to default shows bar collapsed again
        state = state.onModeChanged(HomeWaitingItemsMode.ONLY_WHEN_ITEMS)
        assertTrue(state.isVisible)
        assertFalse(state.isExpanded)

        // Deciding the last item removes the bar entirely
        state = state.onWaitingCountChanged(0)
        assertFalse(state.isVisible)
        assertFalse(state.isExpanded)
    }

    @Test
    fun filterWaitingIncludesOnlyWaitingForUserAndPreferencePersists() {
        val records = listOf(
            ScreenshotRecord(
                id = 1,
                mediaStoreUri = "content://media/external/images/media/1",
                displayName = "shot1.png",
                mimeType = "image/png",
                detectedAt = 1000L,
                status = ScreenshotStatus.WAITING_FOR_USER
            ),
            ScreenshotRecord(
                id = 2,
                mediaStoreUri = "content://media/external/images/media/2",
                displayName = "shot2.png",
                mimeType = "image/png",
                detectedAt = 2000L,
                status = ScreenshotStatus.DELETION_FAILED
            ),
            ScreenshotRecord(
                id = 3,
                mediaStoreUri = "content://media/external/images/media/3",
                displayName = "shot3.png",
                mimeType = "image/png",
                detectedAt = 3000L,
                status = ScreenshotStatus.SCHEDULED
            )
        )
        val filtered = HomeWaitingBarLogic.filterWaiting(records)
        assertEquals(1, filtered.size)
        assertEquals(1L, filtered.first().id)

        val prefs = StanPreferences(context)
        assertEquals(HomeWaitingItemsMode.ONLY_WHEN_ITEMS, prefs.getHomeWaitingItemsMode())
        prefs.setHomeWaitingItemsMode(HomeWaitingItemsMode.NEVER_ON_HOME)
        assertEquals(HomeWaitingItemsMode.NEVER_ON_HOME, prefs.getHomeWaitingItemsMode())
        prefs.setHomeWaitingItemsMode(HomeWaitingItemsMode.ONLY_WHEN_ITEMS)
    }
}
