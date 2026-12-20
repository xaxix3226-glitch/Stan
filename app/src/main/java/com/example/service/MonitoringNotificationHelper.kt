package com.example.service

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.example.detection.StanLogger

enum class MonitoringNotificationStatus(val label: String) {
    SHOWN("Shown"),
    HIDDEN("Hidden")
}

data class OemKeepAliveGuidance(
    val brandName: String,
    val steps: List<String>
)

/**
 * Inspects real OS notification channel state, builds safe fallback intents for
 * hiding only the "Monitoring status" foreground-service channel, and supplies
 * OEM battery/background help for manufacturers known to kill background services.
 */
object MonitoringNotificationHelper {

    private const val TAG = "MonitoringNotifHelper"

    private val AGGRESSIVE_OEM_KEYWORDS = listOf(
        "xiaomi", "redmi", "poco",
        "oppo", "realme", "oneplus",
        "vivo", "iqoo",
        "huawei", "honor",
        "samsung"
    )

    fun getMonitoringChannelStatus(
        context: Context,
        channelId: String = StanNotificationHelper.CHANNEL_MONITORING_ID
    ): MonitoringNotificationStatus {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return MonitoringNotificationStatus.SHOWN
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) {
            return MonitoringNotificationStatus.HIDDEN
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = nm.getNotificationChannel(channelId)
            if (channel != null && channel.importance == NotificationManager.IMPORTANCE_NONE) {
                return MonitoringNotificationStatus.HIDDEN
            }
        }
        return MonitoringNotificationStatus.SHOWN
    }

    fun areAllNotificationsDisabled(context: Context): Boolean {
        return !NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /**
     * Ordered list of system settings intents:
     * 1) Channel notification settings (Monitoring status only)
     * 2) App notification settings
     * 3) App details settings
     */
    fun buildChannelSettingsIntents(
        context: Context,
        channelId: String = StanNotificationHelper.CHANNEL_MONITORING_ID
    ): List<Intent> {
        val pkg = context.packageName
        val intents = mutableListOf<Intent>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intents.add(
                Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                    putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
            intents.add(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            )
        }
        intents.add(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", pkg, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        return intents
    }

    fun openChannelSettings(
        context: Context,
        channelId: String = StanNotificationHelper.CHANNEL_MONITORING_ID
    ): Boolean {
        val intents = buildChannelSettingsIntents(context, channelId)
        for (intent in intents) {
            try {
                context.startActivity(intent)
                return true
            } catch (e: Exception) {
                StanLogger.w(TAG, "Failed intent ${intent.action}: ${e.message}")
            }
        }
        return false
    }

    fun openBatteryOptimizationSettings(context: Context): Boolean {
        val pkg = context.packageName
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$pkg")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", pkg, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
        for (intent in candidates) {
            try {
                context.startActivity(intent)
                return true
            } catch (e: Exception) {
                StanLogger.w(TAG, "Failed battery intent ${intent.action}: ${e.message}")
            }
        }
        return false
    }

    fun isAggressiveOem(manufacturer: String = Build.MANUFACTURER ?: ""): Boolean {
        val normalized = manufacturer.lowercase().trim()
        if (normalized.isEmpty()) return false
        return AGGRESSIVE_OEM_KEYWORDS.any { normalized.contains(it) }
    }

    fun oemGuidance(manufacturer: String = Build.MANUFACTURER ?: ""): OemKeepAliveGuidance {
        val normalized = manufacturer.lowercase().trim()
        return when {
            normalized.contains("xiaomi") || normalized.contains("redmi") || normalized.contains("poco") ->
                OemKeepAliveGuidance(
                    brandName = "Xiaomi / Redmi / Poco",
                    steps = listOf(
                        "Set Battery saver to 'No restrictions' for Stan.",
                        "Enable Autostart for Stan in Security → Permissions.",
                        "Lock Stan in Recents if MIUI closes background apps."
                    )
                )
            normalized.contains("samsung") ->
                OemKeepAliveGuidance(
                    brandName = "Samsung",
                    steps = listOf(
                        "Open App info → Battery and choose 'Unrestricted'.",
                        "Under Device care → Battery → Background usage limits, add Stan to 'Never sleeping apps'."
                    )
                )
            normalized.contains("oneplus") ->
                OemKeepAliveGuidance(
                    brandName = "OnePlus",
                    steps = listOf(
                        "Open App info → Battery usage and enable 'Allow background activity'.",
                        "Turn off 'Optimize battery use' for Stan."
                    )
                )
            normalized.contains("oppo") || normalized.contains("realme") ->
                OemKeepAliveGuidance(
                    brandName = "Oppo / Realme",
                    steps = listOf(
                        "Open App info → Battery usage and allow background activity.",
                        "Enable Auto-launch for Stan in App Management."
                    )
                )
            normalized.contains("vivo") || normalized.contains("iqoo") ->
                OemKeepAliveGuidance(
                    brandName = "Vivo",
                    steps = listOf(
                        "Open App info → Battery and select 'High background power usage' or 'Unrestricted'.",
                        "Allow Autostart for Stan in iManager."
                    )
                )
            normalized.contains("huawei") || normalized.contains("honor") ->
                OemKeepAliveGuidance(
                    brandName = "Huawei / Honor",
                    steps = listOf(
                        "Open App info → Power usage details → App launch.",
                        "Turn off 'Manage automatically' and enable Auto-launch and Run in background."
                    )
                )
            else ->
                OemKeepAliveGuidance(
                    brandName = manufacturer.ifBlank { "Your phone" },
                    steps = listOf(
                        "Open App info → Battery and set Stan to 'Unrestricted'."
                    )
                )
        }
    }
}
