package com.example.data

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.detection.StanLogger

enum class AccessLevel {
    FULL_BACKGROUND,     // Can delete in background without any dialogs (MANAGE_MEDIA or MANAGE_EXTERNAL_STORAGE)
    CONFIRMATION_NEEDED, // Scoped storage active, requires user prompt per delete
    MISSING_STORAGE      // Missing basic read storage permission
}

data class PermissionDiagnosis(
    val accessLevel: AccessLevel,
    val canDeleteSilently: Boolean,
    val hasStorageRead: Boolean,
    val hasMediaManagement: Boolean,
    val hasAllFilesAccess: Boolean,
    val hasExactAlarm: Boolean,
    val hasNotifications: Boolean,
    val hasOverlay: Boolean,
    val isIgnoringBatteryOptimizations: Boolean,
    val title: String,
    val description: String,
    val primaryActionLabel: String?,
    val primaryActionIntent: Intent?
)

object StanPermissionManager {

    fun getRequiredStoragePermissions(): Array<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO
            )
        } else if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    fun hasStorageReadPermission(context: Context): Boolean {
        // If All Files Access (MANAGE_EXTERNAL_STORAGE) is granted, the app can read all storage files
        if (hasAllFilesAccess()) return true

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val fullImages = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
            val userSelected = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ) == PackageManager.PERMISSION_GRANTED
            fullImages || userSelected
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasStorageWritePermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            hasAllFilesAccess() || true // Controlled via Scoped Storage, MANAGE_MEDIA, or MANAGE_EXTERNAL_STORAGE on API 30+
        }
    }

    fun hasMediaManagementPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                MediaStore.canManageMedia(context)
            } catch (e: Exception) {
                false
            }
        } else {
            false
        }
    }

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Environment.isExternalStorageManager()
            } catch (e: Exception) {
                false
            }
        } else {
            false
        }
    }

    fun hasFullStorageControl(): Boolean = hasAllFilesAccess() || (Build.VERSION.SDK_INT < Build.VERSION_CODES.R)

    fun hasManageStorageControl(context: Context): Boolean = hasMediaManagementPermission(context) || hasAllFilesAccess()

    fun canBypassDeleteConfirmation(context: Context): Boolean = canDeleteDirectly(context)

    fun hasExactAlarmPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
            alarmManager?.canScheduleExactAlarms() ?: true
        } else {
            true
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasOverlayPermission(context: Context): Boolean {
        return Settings.canDrawOverlays(context)
    }

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }

    fun getOverlayPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun canDeleteDirectly(context: Context): Boolean {
        // Direct deletion without user prompt works if:
        // 1. App has MANAGE_MEDIA (Android 12+)
        if (hasMediaManagementPermission(context)) return true
        // 2. App has All Files Access (Android 11+)
        if (hasAllFilesAccess()) return true
        // 3. Pre-Android 11 with legacy storage write permission
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R && hasStorageWritePermission(context)) return true
        return false
    }

    fun launchIgnoreBatteryOptimizations(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            try {
                val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (ignored: Exception) {
                launchAppSettings(context)
            }
        }
    }

    fun launchManageMedia(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                val intent = Intent("android.settings.REQUEST_MANAGE_MEDIA").apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return
            } catch (e: Exception) {
                StanLogger.w("StanPermissionManager", "REQUEST_MANAGE_MEDIA direct launch failed: ${e.message}")
            }
        }
        // Fallback to All Files Access
        launchAllFilesAccess(context)
    }

    fun launchAllFilesAccess(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return
            } catch (ignored: Exception) {}

            try {
                val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return
            } catch (ignored: Exception) {}
        }
        launchAppSettings(context)
    }

    fun launchAppSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            StanLogger.e("StanPermissionManager", "Failed to launch app settings: ${e.message}", e)
        }
    }

    fun getManageMediaIntent(context: Context): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent("android.settings.REQUEST_MANAGE_MEDIA").apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            getAllFilesAccessIntent(context)
        }
    }

    fun getAllFilesAccessIntent(context: Context): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } catch (e: Exception) {
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        } else {
            null
        }
    }

    fun getExactAlarmIntent(context: Context): Intent? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            null
        }
    }

    fun getAppSettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun diagnose(context: Context): PermissionDiagnosis {
        val hasRead = hasStorageReadPermission(context)
        val hasMediaManage = hasMediaManagementPermission(context)
        val hasAllFiles = hasAllFilesAccess()
        val hasExact = hasExactAlarmPermission(context)
        val hasNotif = hasNotificationPermission(context)
        val hasOverlay = hasOverlayPermission(context)
        val isBatteryExempt = isIgnoringBatteryOptimizations(context)
        val canSilent = canDeleteDirectly(context)

        return when {
            !hasRead -> {
                PermissionDiagnosis(
                    accessLevel = AccessLevel.MISSING_STORAGE,
                    canDeleteSilently = false,
                    hasStorageRead = false,
                    hasMediaManagement = hasMediaManage,
                    hasAllFilesAccess = hasAllFiles,
                    hasExactAlarm = hasExact,
                    hasNotifications = hasNotif,
                    hasOverlay = hasOverlay,
                    isIgnoringBatteryOptimizations = isBatteryExempt,
                    title = "Storage Access Required",
                    description = "Stan needs permission to read screenshots to monitor and clean them.",
                    primaryActionLabel = "Grant Storage Permission",
                    primaryActionIntent = getAppSettingsIntent(context)
                )
            }
            canSilent -> {
                PermissionDiagnosis(
                    accessLevel = AccessLevel.FULL_BACKGROUND,
                    canDeleteSilently = true,
                    hasStorageRead = true,
                    hasMediaManagement = hasMediaManage,
                    hasAllFilesAccess = hasAllFiles,
                    hasExactAlarm = hasExact,
                    hasNotifications = hasNotif,
                    hasOverlay = hasOverlay,
                    isIgnoringBatteryOptimizations = isBatteryExempt,
                    title = "Silent Deletion Active",
                    description = "Stan can delete expired screenshots directly in the background without user prompts.",
                    primaryActionLabel = if (!isBatteryExempt) "Allow Unrestricted Background" else if (!hasOverlay) "Enable Display Over Other Apps" else null,
                    primaryActionIntent = if (!isBatteryExempt) null else if (!hasOverlay) getOverlayPermissionIntent(context) else null
                )
            }
            else -> {
                // Scoped Storage active without silent delete rights
                val intent = getAllFilesAccessIntent(context) ?: getManageMediaIntent(context) ?: getAppSettingsIntent(context)
                val label = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    "Grant All Files Access"
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    "Enable Media Management"
                } else {
                    "Open App Permissions"
                }
                PermissionDiagnosis(
                    accessLevel = AccessLevel.CONFIRMATION_NEEDED,
                    canDeleteSilently = false,
                    hasStorageRead = true,
                    hasMediaManagement = false,
                    hasAllFilesAccess = false,
                    hasExactAlarm = hasExact,
                    hasNotifications = hasNotif,
                    hasOverlay = hasOverlay,
                    isIgnoringBatteryOptimizations = isBatteryExempt,
                    title = "Full Storage Control (All Files Access) Recommended",
                    description = "Without 'All Files Access' or 'Media Management', Android forces a confirmation dialog for every single deletion. Grant All Files Access to delete screenshots and screen recordings automatically with zero prompts.",
                    primaryActionLabel = label,
                    primaryActionIntent = intent
                )
            }
        }
    }
}
