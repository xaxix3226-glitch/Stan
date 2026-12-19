package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.PermissionDiagnosis
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.isVideo
import com.example.ui.CaptureListGroup
import com.example.ui.StanUiState
import com.example.ui.components.CountdownHelper
import com.example.ui.components.rememberSharedClockMillis
import java.util.Locale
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

private sealed class PriorityBanner {
    data class ActionBanner(
        val title: String,
        val subtitle: String,
        val actionLabel: String,
        val isWarning: Boolean,
        val onAction: () -> Unit
    ) : PriorityBanner()
}

private enum class HomeMediaFilter {
    ALL,
    SCREENSHOTS,
    RECORDINGS
}

private fun formatFreedMb(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 100.0) {
        String.format(Locale.US, "%.0f MB", mb)
    } else if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        val kb = bytes.toDouble() / 1024.0
        String.format(Locale.US, "%.0f KB", kb.coerceAtLeast(1.0))
    }
}

@Composable
fun MainScreen(
    uiState: StanUiState,
    allRecords: List<ScreenshotRecord>,
    permissionDiagnosis: PermissionDiagnosis,
    onTogglePrivacyMode: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenGroup: (CaptureListGroup) -> Unit,
    onOpenViewer: (ScreenshotRecord) -> Unit,
    onEnableMonitoring: () -> Unit,
    onPauseMonitoring: () -> Unit,
    onResumeMonitoring: () -> Unit,
    onScanDevice: () -> Unit,
    onFixStoragePermission: () -> Unit,
    onFixOverlayPermission: () -> Unit,
    onToggleBulkSelect: (Long) -> Unit,
    onSelectAll: (List<Long>) -> Unit,
    onClearBulk: () -> Unit,
    onSetRetention: (Long, RetentionType) -> Unit,
    onCustomRetention: (Long, Long, String) -> Unit,
    onKeep: (Long) -> Unit,
    onDeleteNow: (ScreenshotRecord) -> Unit,
    onBulkSetRetention: (RetentionType) -> Unit,
    onBulkCustomRetention: (Long, String) -> Unit,
    onBulkKeep: () -> Unit,
    onBulkDeleteNow: () -> Unit
) {
    // Scheduled captures sorted soonest deletion first (includes both screenshots & recordings)
    val scheduledRecords = remember(allRecords) {
        filterRecordsForGroup(allRecords, CaptureListGroup.SCHEDULED)
    }

    val scheduledShotCount = remember(scheduledRecords) {
        scheduledRecords.count { !it.isVideo }
    }
    val scheduledVideoCount = remember(scheduledRecords) {
        scheduledRecords.count { it.isVideo }
    }
    var homeMediaFilter by remember { mutableStateOf(HomeMediaFilter.ALL) }

    val filteredScheduled = remember(scheduledRecords, homeMediaFilter) {
        when (homeMediaFilter) {
            HomeMediaFilter.ALL -> scheduledRecords
            HomeMediaFilter.SCREENSHOTS -> scheduledRecords.filter { !it.isVideo }
            HomeMediaFilter.RECORDINGS -> scheduledRecords.filter { it.isVideo }
        }
    }

    val hasUrgentScheduled = remember(scheduledRecords) {
        val checkNow = System.currentTimeMillis()
        scheduledRecords.any { CountdownHelper.isUnderOneHour(it.scheduledDeletionAt, checkNow) }
    }
    val nowMs = rememberSharedClockMillis(hasUrgentItem = hasUrgentScheduled)

    val enabledPresets = remember(uiState.popupPresets) {
        uiState.popupPresets.filter { it.isMainSlot || it.enabled }
    }

    var showBulkTimerDialog by remember { mutableStateOf(false) }

    BackHandler(enabled = uiState.isBulkMode) {
        onClearBulk()
    }

    // Single optional alert banner for missing permissions (monitoring off/paused are handled
    // prominently inside the Monitoring card directly underneath, matching v2 design page 2).
    val banner: PriorityBanner.ActionBanner? = when {
        !permissionDiagnosis.hasStorageRead -> PriorityBanner.ActionBanner(
            title = "Photo access missing",
            subtitle = "Required to detect screenshots and recordings",
            actionLabel = "Allow",
            isWarning = false,
            onAction = onFixStoragePermission
        )
        !permissionDiagnosis.hasOverlay -> PriorityBanner.ActionBanner(
            title = "Overlay permission missing",
            subtitle = "Needed to show quick timer pop-ups over other apps",
            actionLabel = "Allow",
            isWarning = true,
            onAction = onFixOverlayPermission
        )
        else -> null
    }

    val previewScheduled = remember(filteredScheduled) {
        filteredScheduled.take(8)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StanBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("main_screen_content")
    ) {
        // Header: Red bold STAN + tagline + Eye toggle + Settings gear + Scan Device pill
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.app_name).uppercase(Locale.US),
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                    color = StanRed,
                    letterSpacing = 0.6.sp,
                    modifier = Modifier.testTag("header_brand_title")
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onTogglePrivacyMode,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("header_privacy_toggle_btn")
                    ) {
                        Icon(
                            imageVector = if (uiState.isPrivacyModeEnabled) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (uiState.isPrivacyModeEnabled) "Show capture previews" else "Hide capture previews",
                            tint = if (uiState.isPrivacyModeEnabled) StanRedLight else StanTextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("header_settings_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = StanTextPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Your screenshots. Your rules.",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = StanTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("header_status_text")
                )
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    onClick = onScanDevice,
                    enabled = !uiState.isScanning,
                    shape = RoundedCornerShape(24.dp),
                    color = StanSurface,
                    border = BorderStroke(1.dp, StanBorder),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("header_scan_device_btn")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (uiState.isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                color = StanRedLight,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                tint = StanRedLight,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (uiState.isScanning) "Scanning..." else "Scan Device",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = StanTextPrimary
                        )
                    }
                }
            }
        }

        // Single optional priority banner
        AnimatedVisibility(
            visible = banner != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            banner?.let { b ->
                val accent = if (b.isWarning) StanWarning else StanRed
                val container = if (b.isWarning) StanSurfaceVariant else StanRedContainer
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .testTag("priority_fix_banner"),
                    color = container,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, accent.copy(alpha = 0.45f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column {
                                Text(
                                    text = b.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StanTextPrimary
                                )
                                Text(
                                    text = b.subtitle,
                                    fontSize = 11.sp,
                                    color = StanTextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Button(
                            onClick = b.onAction,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accent,
                                contentColor = if (b.isWarning) Color.Black else Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .heightIn(min = 40.dp)
                                .testTag("priority_banner_action_btn")
                        ) {
                            Text(
                                text = b.actionLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Multi-select toolbar when long-press selection is active on Home list
        AnimatedVisibility(visible = uiState.isBulkMode) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("home_multi_select_bar"),
                color = StanSurfaceHighlight,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, StanRed.copy(alpha = 0.55f))
            ) {
                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onClearBulk,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear selection",
                                    tint = StanTextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = "${uiState.bulkSelection.size} selected",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = StanTextPrimary
                            )
                        }

                        TextButton(
                            onClick = { onSelectAll(previewScheduled.map { it.id }) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = StanTextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("All", fontSize = 12.sp, color = StanTextSecondary)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showBulkTimerDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StanBorder),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = StanSurface,
                                contentColor = StanTextPrimary
                            )
                        ) {
                            Text("Timer", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = onBulkKeep,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 44.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StanBorder),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = StanSurface,
                                contentColor = StanSuccess
                            )
                        ) {
                            Text("Keep", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }

                        Button(
                            onClick = onBulkDeleteNow,
                            modifier = Modifier
                                .weight(1.2f)
                                .heightIn(min = 44.dp),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StanRed,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Delete now", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("home_content_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Monitoring status card matching v2 PDF page 2
            item(key = "monitoring_status_card") {
                val (dotColor, title, subtitle, actionLabel, actionIcon, actionCallback) = when {
                    !uiState.isMonitoringEnabled -> MonitoringCardState(
                        dotColor = StanRed,
                        title = "Monitoring Off",
                        subtitle = "Turn on to watch for new captures",
                        actionLabel = "Turn on",
                        actionIcon = Icons.Default.PlayArrow,
                        onAction = onEnableMonitoring
                    )
                    uiState.isPaused -> MonitoringCardState(
                        dotColor = StanWarning,
                        title = "Monitoring Paused",
                        subtitle = "New captures won't be timed until resumed",
                        actionLabel = "Resume",
                        actionIcon = Icons.Default.PlayArrow,
                        onAction = onResumeMonitoring
                    )
                    else -> MonitoringCardState(
                        dotColor = StanSuccess,
                        title = "Monitoring Active",
                        subtitle = "Tracking new screenshots & recordings",
                        actionLabel = "Pause",
                        actionIcon = Icons.Default.Pause,
                        onAction = onPauseMonitoring
                    )
                }

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("monitoring_status_card"),
                    color = StanSurface,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, StanBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StanTextPrimary
                                )
                                Text(
                                    text = subtitle,
                                    fontSize = 12.sp,
                                    color = StanTextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(10.dp))

                        OutlinedButton(
                            onClick = actionCallback,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, StanBorder),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = StanSurfaceVariant,
                                contentColor = StanTextPrimary
                            ),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("monitoring_card_action_btn")
                        ) {
                            Icon(
                                imageVector = actionIcon,
                                contentDescription = null,
                                tint = StanTextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = actionLabel,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // 4 Tappable stat cards opening the one reusable CategoryListScreen
            item(key = "stat_cards_grid") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HomeStatCard(
                            title = "Scheduled",
                            subtitle = "$scheduledShotCount shots · $scheduledVideoCount videos",
                            count = uiState.scheduledCount,
                            icon = Icons.Default.Schedule,
                            accent = StanRedLight,
                            testTag = "stat_card_scheduled",
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenGroup(CaptureListGroup.SCHEDULED) }
                        )
                        HomeStatCard(
                            title = "Expiring Soon",
                            subtitle = "Within 24 hours",
                            count = uiState.expiringSoonCount,
                            icon = Icons.Default.HourglassTop,
                            accent = StanWarning,
                            testTag = "stat_card_expiring_soon",
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenGroup(CaptureListGroup.EXPIRING_SOON) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        HomeStatCard(
                            title = "Kept",
                            subtitle = "Saved permanently",
                            count = uiState.keptCount,
                            icon = Icons.Default.Star,
                            accent = StanSuccess,
                            testTag = "stat_card_kept",
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenGroup(CaptureListGroup.KEPT) }
                        )
                        HomeStatCard(
                            title = "Cleaned",
                            subtitle = "${formatFreedMb(uiState.cleanedTotalBytes)} freed",
                            count = uiState.cleanedCount,
                            icon = Icons.Default.Check,
                            accent = StanTextSecondary,
                            testTag = "stat_card_cleaned",
                            modifier = Modifier.weight(1f),
                            onClick = { onOpenGroup(CaptureListGroup.CLEANED) }
                        )
                    }
                }
            }

            // Quick bar to open items awaiting user decision / failed deletion
            if (uiState.toReviewCount > 0) {
                item(key = "to_review_bar") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, StanWarning.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .clickable { onOpenGroup(CaptureListGroup.TO_REVIEW) }
                            .testTag("home_to_review_card"),
                        color = StanSurfaceVariant
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(StanWarning)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "${uiState.toReviewCount} waiting for review",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StanTextPrimary
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "Review",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StanWarning
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = StanWarning,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // "SCHEDULED" section header with "View all (N) >" and inline All/Screenshots/Recordings filter pills
            item(key = "scheduled_section_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "SCHEDULED",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = StanTextSecondary,
                            letterSpacing = 1.0.sp
                        )

                        TextButton(
                            onClick = { onOpenGroup(CaptureListGroup.SCHEDULED) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("home_view_all_scheduled_btn")
                        ) {
                            Text(
                                text = "View all (${scheduledRecords.size})",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = StanRedLight
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = StanRedLight,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        HomeFilterPill(
                            label = "All",
                            count = scheduledRecords.size,
                            selected = homeMediaFilter == HomeMediaFilter.ALL,
                            testTag = "home_filter_all_pill",
                            onClick = { homeMediaFilter = HomeMediaFilter.ALL }
                        )
                        HomeFilterPill(
                            label = "Screenshots",
                            count = scheduledShotCount,
                            selected = homeMediaFilter == HomeMediaFilter.SCREENSHOTS,
                            testTag = "home_filter_screenshots_pill",
                            onClick = { homeMediaFilter = HomeMediaFilter.SCREENSHOTS }
                        )
                        HomeFilterPill(
                            label = "Recordings",
                            count = scheduledVideoCount,
                            selected = homeMediaFilter == HomeMediaFilter.RECORDINGS,
                            testTag = "home_filter_recordings_pill",
                            onClick = { homeMediaFilter = HomeMediaFilter.RECORDINGS }
                        )
                    }
                }
            }

            if (previewScheduled.isEmpty()) {
                item(key = "empty_scheduled_card") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, StanBorder, RoundedCornerShape(18.dp)),
                        color = StanSurface,
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = StanRedLight,
                                modifier = Modifier.size(28.dp)
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "No scheduled captures",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = StanTextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Screenshots and screen recordings with a timer appear here, soonest first.",
                                fontSize = 12.sp,
                                color = StanTextSecondary
                            )
                        }
                    }
                }
            } else {
                // Shows BOTH screenshots AND screen recordings (with a small "Recording" tag)
                items(previewScheduled, key = { it.id }) { record ->
                    CaptureListItemRow(
                        record = record,
                        nowMs = nowMs,
                        enabledPresets = enabledPresets,
                        isPrivacyMode = uiState.isPrivacyModeEnabled,
                        isBulkMode = uiState.isBulkMode,
                        isSelected = uiState.bulkSelection.contains(record.id),
                        onClick = {
                            if (uiState.isBulkMode) {
                                onToggleBulkSelect(record.id)
                            } else {
                                onOpenViewer(record)
                            }
                        },
                        onLongClick = { onToggleBulkSelect(record.id) },
                        onSetRetention = { ret -> onSetRetention(record.id, ret) },
                        onCustomRetention = { ms, key -> onCustomRetention(record.id, ms, key) },
                        onKeep = { onKeep(record.id) },
                        onDeleteNow = { onDeleteNow(record) }
                    )
                }
            }
        }
    }

    if (showBulkTimerDialog) {
        AlertDialog(
            onDismissRequest = { showBulkTimerDialog = false },
            containerColor = StanSurface,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = "Change timer (${uiState.bulkSelection.size})",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = StanTextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    enabledPresets.forEach { preset ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, StanBorder, RoundedCornerShape(12.dp))
                                .clickable {
                                    showBulkTimerDialog = false
                                    val (ret, ms, key) = preset.resolveRetention()
                                    if (ret == RetentionType.CUSTOM && key != null) {
                                        onBulkCustomRetention(ms, key)
                                    } else {
                                        onBulkSetRetention(ret)
                                    }
                                },
                            color = StanBackground
                        ) {
                            Box(
                                contentAlignment = Alignment.CenterStart,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = preset.fullDisplay,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = StanTextPrimary
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBulkTimerDialog = false }) {
                    Text("Close", color = StanTextSecondary)
                }
            }
        )
    }
}

private data class MonitoringCardState(
    val dotColor: Color,
    val title: String,
    val subtitle: String,
    val actionLabel: String,
    val actionIcon: ImageVector,
    val onAction: () -> Unit
)

@Composable
private fun HomeFilterPill(
    label: String,
    count: Int,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = if (selected) StanRed else StanSurface,
        border = if (selected) null else BorderStroke(1.dp, StanBorder),
        modifier = Modifier
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = if (selected) Color.White else StanTextPrimary
            )
            Text(
                text = count.toString(),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (selected) Color.White.copy(alpha = 0.85f) else StanTextMuted
            )
        }
    }
}

@Composable
private fun HomeStatCard(
    title: String,
    subtitle: String,
    count: Int,
    icon: ImageVector,
    accent: Color,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .border(1.dp, StanBorder, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        color = StanSurface,
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = StanTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = count.toString(),
                fontSize = 28.sp,
                fontWeight = FontWeight.Black,
                color = StanTextPrimary
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = StanTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = StanTextMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}
