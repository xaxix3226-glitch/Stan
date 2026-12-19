package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PauseCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CustomTimeUnit
import com.example.data.PermissionDiagnosis
import com.example.data.StanPermissionManager
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import com.example.service.ScreenshotMonitorService
import com.example.ui.PauseOption
import com.example.ui.QuickDecisionOverlayManager
import com.example.ui.StanUiState
import com.example.ui.components.PresetEditorDialog
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedContainer
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSuccess
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanSurfaceVariant
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import com.example.ui.theme.StanWarning
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    uiState: StanUiState,
    permissionDiagnosis: PermissionDiagnosis,
    onBack: () -> Unit,
    onToggleMonitoring: (Boolean) -> Unit,
    onPauseMonitoring: (PauseOption) -> Unit,
    onResumeMonitoring: () -> Unit,
    onSetDefaultRetention: (String) -> Unit,
    onSavePopupPreset: (Int, Long, CustomTimeUnit, Boolean) -> Unit,
    onResetPopupPresets: () -> Unit,
    onTogglePrivacyMode: (Boolean) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleDailyDigest: (Boolean) -> Unit,
    onSetDailyDigestTime: (Int, Int) -> Unit,
    onToggleDeletionConfirmation: (Boolean) -> Unit,
    onRequestStoragePermission: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onImportExistingCaptures: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val stanPrefs = remember(context) { StanPreferences(context) }
    val isServiceRunning by ScreenshotMonitorService.isRunningFlow.collectAsState()
    val isOverlayShowing by QuickDecisionOverlayManager.isOverlayShowingFlow.collectAsState()
    var showPauseMenu by remember { mutableStateOf(false) }
    var showPresetEditorDialog by remember { mutableStateOf(false) }
    var showDigestTimePicker by remember { mutableStateOf(false) }
    var isDiagnosticsLogExpanded by remember { mutableStateOf(false) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onRefreshPermissions()
        if (!granted) {
            StanPermissionManager.launchAppSettings(context)
        }
    }

    val formattedCleanedMB = remember(uiState.cleanedTotalBytes) {
        String.format(Locale.US, "%.1f", uiState.cleanedTotalBytes / (1024.0 * 1024.0))
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StanBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("settings_screen_content")
    ) {
        // Header with Back Arrow + Title
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("settings_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = StanTextPrimary,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = "Settings",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = StanTextPrimary
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // CARD 1: Monitoring (toggle, pause)
            SettingsCard(
                title = "Monitoring",
                testTag = "settings_card_monitoring"
            ) {
                SettingToggleRow(
                    title = "Watch for new captures",
                    subtitle = "Automatically detect screenshots and recordings",
                    checked = uiState.isMonitoringEnabled,
                    testTag = "toggle_monitoring_switch",
                    onCheckedChange = onToggleMonitoring
                )

                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.PauseCircle,
                            contentDescription = null,
                            tint = if (uiState.isPaused) StanWarning else StanTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Pause monitoring",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = StanTextPrimary
                            )
                            Text(
                                text = if (uiState.isPaused) "Currently paused" else "Temporarily snooze new captures",
                                fontSize = 12.sp,
                                color = if (uiState.isPaused) StanWarning else StanTextMuted
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    if (uiState.isPaused) {
                        Button(
                            onClick = onResumeMonitoring,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StanSuccess,
                                contentColor = Color.Black
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("resume_btn_settings")
                        ) {
                            Text("Resume", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Box {
                            OutlinedButton(
                                onClick = { showPauseMenu = true },
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .testTag("pause_btn_settings"),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, StanBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = StanTextPrimary)
                            ) {
                                Text("Pause", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }

                            DropdownMenu(
                                expanded = showPauseMenu,
                                onDismissRequest = { showPauseMenu = false },
                                modifier = Modifier
                                    .background(StanSurfaceHighlight)
                                    .border(1.dp, StanBorder, RoundedCornerShape(12.dp))
                            ) {
                                PauseOption.entries.forEach { option ->
                                    DropdownMenuItem(
                                        text = { Text(option.label, color = StanTextPrimary, fontSize = 13.sp) },
                                        onClick = {
                                            showPauseMenu = false
                                            onPauseMonitoring(option)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // CARD 2: Default timer + edit pop-up quick timers
            SettingsCard(
                title = "Default timer",
                testTag = "settings_card_default_timer"
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "Applied automatically when a new capture is detected",
                        fontSize = 12.sp,
                        color = StanTextSecondary
                    )

                    Spacer(modifier = Modifier.height(12.dp))

                    val defaultRules = listOf(
                        StanPreferences.DEFAULT_RULE_ASK to "Ask me",
                        StanPreferences.DEFAULT_RULE_10_MIN to "10 min",
                        StanPreferences.DEFAULT_RULE_1_HOUR to "1 hour",
                        StanPreferences.DEFAULT_RULE_3_DAYS to "3 days",
                        StanPreferences.DEFAULT_RULE_14_DAYS to "14 days",
                        StanPreferences.DEFAULT_RULE_30_DAYS to "30 days",
                        StanPreferences.DEFAULT_RULE_KEEP to "Keep"
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        defaultRules.forEach { (ruleKey, label) ->
                            val selected = uiState.defaultRetentionRule == ruleKey
                            Surface(
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .border(
                                        1.dp,
                                        if (selected) StanRed else StanBorder,
                                        RoundedCornerShape(14.dp)
                                    )
                                    .clickable { onSetDefaultRetention(ruleKey) }
                                    .testTag("default_rule_${ruleKey.lowercase()}"),
                                color = if (selected) StanRedContainer else StanSurfaceHighlight
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) StanRedLight else StanTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Quick presets",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = StanTextPrimary
                            )
                            Text(
                                text = "4 Main slots (always shown) + 4 Extra slots (toggleable)",
                                fontSize = 12.sp,
                                color = StanTextMuted
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = { showPresetEditorDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StanRed.copy(alpha = 0.65f)),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = StanRedContainer,
                                contentColor = StanRedLight
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_customize_presets_btn")
                        ) {
                            Text("Edit", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    val mainPresets = uiState.popupPresets.filter { it.isMainSlot }
                    val extraPresets = uiState.popupPresets.filter { it.isExtraSlot }

                    Text(
                        text = "MAIN",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = StanTextMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        mainPresets.forEach { preset ->
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, StanRed.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                                color = StanSurfaceHighlight
                            ) {
                                Text(
                                    text = preset.buttonLabel,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StanTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(
                        text = "EXTRA",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                        color = StanTextMuted
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        extraPresets.forEach { preset ->
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, StanBorder, RoundedCornerShape(12.dp)),
                                color = if (preset.enabled) StanSurfaceHighlight else StanSurfaceVariant
                            ) {
                                Text(
                                    text = if (preset.enabled) preset.buttonLabel else "Off",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = if (preset.enabled) StanTextSecondary else StanTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
            }

            // CARD 3: Notifications (review alerts + optional Daily digest)
            SettingsCard(
                title = "Notifications",
                testTag = "settings_card_notifications"
            ) {
                SettingToggleRow(
                    title = "Review alerts",
                    subtitle = "Show a reminder when captures await review",
                    checked = uiState.notificationsEnabled,
                    testTag = "toggle_notifications_switch",
                    onCheckedChange = onToggleNotifications
                )

                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                SettingToggleRow(
                    title = "Daily digest",
                    subtitle = "Quiet once-a-day summary of items expiring in 24 hours",
                    checked = uiState.dailyDigestEnabled,
                    testTag = "toggle_daily_digest_switch",
                    onCheckedChange = onToggleDailyDigest
                )

                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                val digestTimeText = remember(uiState.dailyDigestHour, uiState.dailyDigestMinute) {
                    String.format(Locale.US, "%02d:%02d", uiState.dailyDigestHour, uiState.dailyDigestMinute)
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable { showDigestTimePicker = true }
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("daily_digest_time_row"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Digest time",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (uiState.dailyDigestEnabled) StanTextPrimary else StanTextSecondary
                        )
                        Text(
                            text = "Skipped if your phone wakes after 21:00",
                            fontSize = 12.sp,
                            color = StanTextMuted
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = StanSurfaceHighlight,
                        border = BorderStroke(
                            1.dp,
                            if (uiState.dailyDigestEnabled) StanRed.copy(alpha = 0.6f) else StanBorder
                        )
                    ) {
                        Text(
                            text = digestTimeText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (uiState.dailyDigestEnabled) StanRedLight else StanTextSecondary,
                            modifier = Modifier
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("daily_digest_time_value")
                        )
                    }
                }
            }

            // CARD 4: Privacy (hide previews, confirm before Delete now)
            SettingsCard(
                title = "Privacy",
                testTag = "settings_card_privacy"
            ) {
                SettingToggleRow(
                    title = "Hide previews",
                    subtitle = "Pixelate thumbnails in the list and preview sheet",
                    checked = uiState.isPrivacyModeEnabled,
                    testTag = "toggle_privacy_mode_switch",
                    onCheckedChange = onTogglePrivacyMode
                )

                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                SettingToggleRow(
                    title = "Confirm before Delete now",
                    subtitle = "Ask for confirmation before immediate removal",
                    checked = uiState.showDeletionConfirmation,
                    testTag = "toggle_deletion_confirmation_switch",
                    onCheckedChange = onToggleDeletionConfirmation
                )
            }

            // CARD 4: Access checklist (green or red dot per permission, with a Fix button)
            SettingsCard(
                title = "Access checklist",
                testTag = "settings_card_access"
            ) {
                AccessChecklistRow(
                    name = "Photos & videos",
                    subtitle = "Detect new screenshots and recordings",
                    isGranted = permissionDiagnosis.hasStorageRead,
                    testTag = "access_row_storage",
                    onFix = onRequestStoragePermission
                )

                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                AccessChecklistRow(
                    name = "Display over other apps",
                    subtitle = "Show the quick timer pop-up immediately",
                    isGranted = permissionDiagnosis.hasOverlay,
                    testTag = "access_row_overlay",
                    onFix = {
                        try {
                            context.startActivity(StanPermissionManager.getOverlayPermissionIntent(context))
                        } catch (_: Exception) {
                            StanPermissionManager.launchAppSettings(context)
                        }
                    }
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    HorizontalDivider(color = StanBorder, thickness = 1.dp)
                    AccessChecklistRow(
                        name = "Notifications",
                        subtitle = "Keep background watcher active & notify if needed",
                        isGranted = permissionDiagnosis.hasNotifications,
                        testTag = "access_row_notifications",
                        onFix = {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    )
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    HorizontalDivider(color = StanBorder, thickness = 1.dp)
                    AccessChecklistRow(
                        name = "Silent auto-delete",
                        subtitle = "Delete expired captures without system prompts",
                        isGranted = permissionDiagnosis.canDeleteSilently,
                        testTag = "access_row_silent_delete",
                        onFix = {
                            StanPermissionManager.launchManageMedia(context)
                        }
                    )
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    HorizontalDivider(color = StanBorder, thickness = 1.dp)
                    AccessChecklistRow(
                        name = "Exact timers",
                        subtitle = "Fire deletion alarms on schedule",
                        isGranted = permissionDiagnosis.hasExactAlarm,
                        testTag = "access_row_exact_alarm",
                        onFix = {
                            val intent = StanPermissionManager.getExactAlarmIntent(context)
                            if (intent != null) {
                                try {
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    StanPermissionManager.launchAppSettings(context)
                                }
                            }
                        }
                    )
                }

                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                AccessChecklistRow(
                    name = "Unrestricted battery",
                    subtitle = "Prevent Android from stopping monitoring",
                    isGranted = permissionDiagnosis.isIgnoringBatteryOptimizations,
                    testTag = "access_row_battery",
                    onFix = {
                        StanPermissionManager.launchIgnoreBatteryOptimizations(context)
                    }
                )
            }

            // CARD 5: Library (stats, import existing captures)
            SettingsCard(
                title = "Library",
                testTag = "settings_card_library"
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LibraryStatPill(
                            label = "Tracked",
                            value = "${uiState.trackedTotalCount}",
                            modifier = Modifier.weight(1f)
                        )
                        LibraryStatPill(
                            label = "Deleted",
                            value = "${uiState.cleanedCount}",
                            modifier = Modifier.weight(1f)
                        )
                        LibraryStatPill(
                            label = "Freed",
                            value = "$formattedCleanedMB MB",
                            accentValue = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = onImportExistingCaptures,
                        enabled = !uiState.isScanning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StanRed,
                            contentColor = Color.White,
                            disabledContainerColor = StanSurfaceHighlight,
                            disabledContentColor = StanTextMuted
                        ),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("import_existing_captures_btn")
                    ) {
                        if (uiState.isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = StanRedLight,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Scanning device...", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Import existing captures", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // CARD 6: Diagnostics (live status, last scan/capture, lazy last-50 log viewer, export share)
            SettingsCard(
                title = "Diagnostics",
                testTag = "settings_card_diagnostics"
            ) {
                val lastScanTs = stanPrefs.getLastScanTimestamp()
                val lastCaptureTs = stanPrefs.getLastCaptureTimestamp()
                val lastCaptureName = stanPrefs.getLastCaptureName()

                val lastScanText = remember(lastScanTs) {
                    if (lastScanTs > 0L) StanLogger.formatExportTime(lastScanTs) else "Never"
                }
                val lastCaptureText = remember(lastCaptureTs, lastCaptureName) {
                    if (lastCaptureTs > 0L) {
                        val name = lastCaptureName?.takeIf { it.isNotBlank() } ?: "Capture"
                        "$name · ${StanLogger.formatExportTime(lastCaptureTs)}"
                    } else {
                        "None yet"
                    }
                }

                DiagnosticStatusRow(
                    label = "Service running",
                    value = if (isServiceRunning) "Yes" else "No",
                    dotColor = if (isServiceRunning) StanSuccess else StanRed,
                    testTag = "diag_service_running"
                )
                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                DiagnosticStatusRow(
                    label = "Overlay currently shown",
                    value = if (isOverlayShowing) "Yes" else "No",
                    dotColor = if (isOverlayShowing) StanWarning else StanTextMuted,
                    testTag = "diag_overlay_showing"
                )
                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                DiagnosticDetailRow(
                    label = "Last scan",
                    value = lastScanText,
                    testTag = "diag_last_scan"
                )
                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                DiagnosticDetailRow(
                    label = "Last capture detected",
                    value = lastCaptureText,
                    testTag = "diag_last_capture"
                )
                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                // Export log button
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    OutlinedButton(
                        onClick = {
                            val header = buildString {
                                appendLine("Stan Diagnostics Snapshot")
                                appendLine("Android API: ${Build.VERSION.SDK_INT} (${Build.MODEL})")
                                appendLine("Monitoring enabled: ${uiState.isMonitoringEnabled}")
                                appendLine("Paused: ${uiState.isPaused}")
                                appendLine("Service running: ${if (isServiceRunning) "Yes" else "No"}")
                                appendLine("Overlay shown: ${if (isOverlayShowing) "Yes" else "No"}")
                                appendLine("Last scan: $lastScanText")
                                appendLine("Last capture: $lastCaptureText")
                            }
                            val payload = StanLogger.formatForExport(header)
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "Stan Diagnostic Log")
                                putExtra(Intent.EXTRA_TEXT, payload)
                            }
                            try {
                                context.startActivity(Intent.createChooser(sendIntent, "Export diagnostic log"))
                            } catch (e: Exception) {
                                StanLogger.w("SettingsScreen", "Failed to open share chooser: ${e.message}")
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, StanBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StanTextPrimary),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("export_log_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Export log", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                HorizontalDivider(color = StanBorder, thickness = 1.dp)

                // Collapsible last 50 log lines — StanLogger is ONLY collected when expanded.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .clickable { isDiagnosticsLogExpanded = !isDiagnosticsLogExpanded }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("toggle_activity_log_btn"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent log (last 50 lines)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = StanTextPrimary
                    )
                    Icon(
                        imageVector = if (isDiagnosticsLogExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (isDiagnosticsLogExpanded) "Collapse diagnostic log" else "Expand diagnostic log",
                        tint = StanTextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                AnimatedVisibility(visible = isDiagnosticsLogExpanded) {
                    DiagnosticLogViewer()
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    if (showPresetEditorDialog) {
        PresetEditorDialog(
            presets = uiState.popupPresets,
            onSavePreset = onSavePopupPreset,
            onResetDefaults = onResetPopupPresets,
            onDismiss = { showPresetEditorDialog = false }
        )
    }

    if (showDigestTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = uiState.dailyDigestHour,
            initialMinute = uiState.dailyDigestMinute,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showDigestTimePicker = false },
            containerColor = StanSurface,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = "Daily digest time",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = StanTextPrimary
                )
            },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TimePicker(
                        state = pickerState,
                        colors = TimePickerDefaults.colors(
                            clockDialColor = StanSurfaceHighlight,
                            selectorColor = StanRed,
                            periodSelectorBorderColor = StanBorder,
                            timeSelectorSelectedContainerColor = StanRedContainer,
                            timeSelectorSelectedContentColor = StanRedLight,
                            timeSelectorUnselectedContainerColor = StanSurfaceHighlight,
                            timeSelectorUnselectedContentColor = StanTextPrimary,
                            clockDialSelectedContentColor = Color.White,
                            clockDialUnselectedContentColor = StanTextSecondary
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDigestTimePicker = false
                        onSetDailyDigestTime(pickerState.hour, pickerState.minute)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StanRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("daily_digest_time_confirm_btn")
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDigestTimePicker = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel", color = StanTextSecondary)
                }
            }
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    testTag: String,
    content: @Composable () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title.uppercase(Locale.US),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.1.sp,
            color = StanTextMuted,
            modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .border(1.dp, StanBorder, RoundedCornerShape(18.dp))
                .testTag(testTag),
            color = StanSurface
        ) {
            Column {
                content()
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = StanTextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = StanTextMuted
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = StanRed,
                uncheckedThumbColor = StanTextMuted,
                uncheckedTrackColor = StanSurfaceHighlight
            )
        )
    }
}

@Composable
private fun AccessChecklistRow(
    name: String,
    subtitle: String,
    isGranted: Boolean,
    testTag: String,
    onFix: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (isGranted) StanSuccess else StanRed)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = name,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = StanTextPrimary
                )
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = StanTextMuted
                )
            }
        }

        if (!isGranted) {
            Spacer(modifier = Modifier.width(10.dp))
            Button(
                onClick = onFix,
                colors = ButtonDefaults.buttonColors(
                    containerColor = StanRed,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                modifier = Modifier
                    .heightIn(min = 40.dp)
                    .testTag("${testTag}_fix_btn")
            ) {
                Text("Fix", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun LibraryStatPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accentValue: Boolean = false
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, StanBorder, RoundedCornerShape(14.dp)),
        color = StanSurfaceHighlight
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = value,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = if (accentValue) StanRedLight else StanTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                color = StanTextMuted
            )
        }
    }
}

@Composable
private fun DiagnosticStatusRow(
    label: String,
    value: String,
    dotColor: Color,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = StanTextPrimary
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = value,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = StanTextSecondary
            )
        }
    }
}

@Composable
private fun DiagnosticDetailRow(
    label: String,
    value: String,
    testTag: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = StanTextMuted
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = StanTextPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DiagnosticLogViewer() {
    // Collected ONLY while this composable is in composition (when Diagnostics log is expanded).
    val logVersion by StanLogger.logVersion.collectAsState()
    val recentLogs = remember(logVersion) {
        StanLogger.getRecentLogs(StanLogger.DEFAULT_VISIBLE_LINES)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
    ) {
        if (recentLogs.isEmpty()) {
            Surface(
                color = StanSurfaceVariant,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, StanBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "No recent activity logged yet.",
                    fontSize = 12.sp,
                    color = StanTextMuted,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Showing ${recentLogs.size} newest entries",
                    fontSize = 11.sp,
                    color = StanTextMuted
                )
                TextButton(
                    onClick = { StanLogger.clearLogs() },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("clear_diagnostic_logs_btn")
                ) {
                    Text(
                        "Clear log",
                        fontSize = 12.sp,
                        color = StanRedLight,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Surface(
                color = StanBackground,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, StanBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    recentLogs.forEach { entry ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = entry.tag,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (entry.isError) StanRedLight else StanTextSecondary
                                )
                                Text(
                                    text = entry.formattedTime,
                                    fontSize = 10.sp,
                                    color = StanTextMuted
                                )
                            }
                            Text(
                                text = entry.message,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = if (entry.isError) StanRedLight else StanTextPrimary,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

