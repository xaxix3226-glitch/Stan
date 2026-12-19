package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PopupPreset
import com.example.data.RetentionHelper
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.isVideo
import com.example.ui.CaptureListGroup
import com.example.ui.StanUiState
import com.example.ui.components.CountdownHelper
import com.example.ui.components.PrivateThumbnail
import com.example.ui.components.rememberSharedClockMillis
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedContainer
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSuccess
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import com.example.ui.theme.StanWarning
import java.util.Locale

enum class MediaTypeFilter(val label: String) {
    ALL("All"),
    SCREENSHOTS("Screenshots"),
    RECORDINGS("Recordings")
}

fun filterRecordsForGroup(
    allRecords: List<ScreenshotRecord>,
    group: CaptureListGroup,
    nowMs: Long = System.currentTimeMillis()
): List<ScreenshotRecord> {
    val next24h = nowMs + (24L * 60L * 60L * 1000L)
    return when (group) {
        CaptureListGroup.SCHEDULED -> allRecords
            .filter { it.status == ScreenshotStatus.SCHEDULED }
            .sortedBy { it.scheduledDeletionAt ?: Long.MAX_VALUE }
        CaptureListGroup.EXPIRING_SOON -> allRecords
            .filter {
                it.status == ScreenshotStatus.SCHEDULED &&
                    it.scheduledDeletionAt != null &&
                    it.scheduledDeletionAt <= next24h
            }
            .sortedBy { it.scheduledDeletionAt ?: Long.MAX_VALUE }
        CaptureListGroup.KEPT -> allRecords
            .filter { it.status == ScreenshotStatus.KEEP }
            .sortedByDescending { it.detectedAt }
        CaptureListGroup.CLEANED -> allRecords
            .filter { it.status == ScreenshotStatus.DELETED }
            .sortedByDescending { it.deletedAt ?: it.updatedAt }
        CaptureListGroup.TO_REVIEW -> allRecords
            .filter {
                it.status == ScreenshotStatus.WAITING_FOR_USER ||
                    it.status == ScreenshotStatus.DELETION_FAILED
            }
            .sortedWith(
                compareBy<ScreenshotRecord> { it.scheduledDeletionAt ?: Long.MAX_VALUE }
                    .thenByDescending { it.detectedAt }
            )
    }
}

@Composable
fun CategoryListScreen(
    group: CaptureListGroup,
    uiState: StanUiState,
    allRecords: List<ScreenshotRecord>,
    onBack: () -> Unit,
    onTogglePrivacyMode: () -> Unit,
    onOpenViewer: (ScreenshotRecord) -> Unit,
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
    var mediaFilter by remember(group) { mutableStateOf(MediaTypeFilter.ALL) }
    var showBulkTimerDialog by remember { mutableStateOf(false) }

    val baseRecords = remember(allRecords, group) {
        filterRecordsForGroup(allRecords, group)
    }

    val allCount = baseRecords.size
    val screenshotsCount = remember(baseRecords) { baseRecords.count { !it.isVideo } }
    val recordingsCount = remember(baseRecords) { baseRecords.count { it.isVideo } }

    val displayedRecords = remember(baseRecords, mediaFilter) {
        when (mediaFilter) {
            MediaTypeFilter.ALL -> baseRecords
            MediaTypeFilter.SCREENSHOTS -> baseRecords.filter { !it.isVideo }
            MediaTypeFilter.RECORDINGS -> baseRecords.filter { it.isVideo }
        }
    }

    val hasUrgent = remember(displayedRecords) {
        val checkNow = System.currentTimeMillis()
        displayedRecords.any {
            it.status == ScreenshotStatus.SCHEDULED &&
                CountdownHelper.isUnderOneHour(it.scheduledDeletionAt, checkNow)
        }
    }
    val nowMs = rememberSharedClockMillis(hasUrgentItem = hasUrgent)

    val enabledPresets = remember(uiState.popupPresets) {
        uiState.popupPresets.filter { it.isMainSlot || it.enabled }
    }

    BackHandler {
        if (uiState.isBulkMode) {
            onClearBulk()
        } else {
            onBack()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StanBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("category_list_screen")
    ) {
        // Header with Back arrow, title, subtitle, privacy toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 8.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    if (uiState.isBulkMode) onClearBulk() else onBack()
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("category_list_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = StanTextPrimary
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = StanTextPrimary
                )
                Text(
                    text = "${group.subtitle} · $allCount",
                    fontSize = 12.sp,
                    color = StanTextSecondary
                )
            }

            IconButton(
                onClick = onTogglePrivacyMode,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("category_list_privacy_btn")
            ) {
                Icon(
                    imageVector = if (uiState.isPrivacyModeEnabled) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (uiState.isPrivacyModeEnabled) "Show previews" else "Hide previews",
                    tint = if (uiState.isPrivacyModeEnabled) StanRedLight else StanTextSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        // Segmented control: All | Screenshots | Recordings, each with a count
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .testTag("media_type_segmented_control"),
            color = StanSurface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, StanBorder)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                listOf(
                    Triple(MediaTypeFilter.ALL, "All", allCount),
                    Triple(MediaTypeFilter.SCREENSHOTS, "Screenshots", screenshotsCount),
                    Triple(MediaTypeFilter.RECORDINGS, "Recordings", recordingsCount)
                ).forEach { (filter, label, count) ->
                    val selected = mediaFilter == filter
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { mediaFilter = filter }
                            .testTag("segment_${filter.name.lowercase()}"),
                        color = if (selected) StanRed else Color.Transparent,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Color.White else StanTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "$count",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color.White.copy(alpha = 0.9f) else StanTextMuted
                            )
                        }
                    }
                }
            }
        }

        // Long-press multi-select action bar
        AnimatedVisibility(visible = uiState.isBulkMode) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("list_multi_select_bar"),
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
                            onClick = { onSelectAll(displayedRecords.map { it.id }) },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DoneAll,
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
                                .heightIn(min = 48.dp)
                                .testTag("bulk_timer_btn"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StanBorder),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = StanSurface,
                                contentColor = StanTextPrimary
                            )
                        ) {
                            Text("Timer", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }

                        OutlinedButton(
                            onClick = onBulkKeep,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("bulk_keep_btn"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, StanBorder),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = StanSurface,
                                contentColor = StanSuccess
                            )
                        ) {
                            Text("Keep", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }

                        Button(
                            onClick = onBulkDeleteNow,
                            modifier = Modifier
                                .weight(1.2f)
                                .heightIn(min = 48.dp)
                                .testTag("bulk_delete_btn"),
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StanRed,
                                contentColor = Color.White
                            )
                        ) {
                            Text("Delete now", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                }
            }
        }

        // Capture list
        if (displayedRecords.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(StanSurface)
                        .border(1.dp, StanBorder, RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = when (group) {
                            CaptureListGroup.CLEANED -> Icons.Default.DeleteSweep
                            CaptureListGroup.SCHEDULED, CaptureListGroup.EXPIRING_SOON -> Icons.Default.Schedule
                            else -> Icons.Default.PhotoLibrary
                        },
                        contentDescription = null,
                        tint = StanRedLight,
                        modifier = Modifier.size(30.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                Text(
                    text = "No ${mediaFilter.label.lowercase()} here",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = StanTextPrimary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = group.subtitle,
                    fontSize = 13.sp,
                    color = StanTextSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("category_items_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(displayedRecords, key = { it.id }) { record ->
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CaptureListItemRow(
    record: ScreenshotRecord,
    nowMs: Long,
    enabledPresets: List<PopupPreset>,
    isPrivacyMode: Boolean,
    isBulkMode: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSetRetention: (RetentionType) -> Unit,
    onCustomRetention: (Long, String) -> Unit,
    onKeep: () -> Unit,
    onDeleteNow: () -> Unit
) {
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }

    val isFailed = record.status == ScreenshotStatus.DELETION_FAILED
    val borderColor = when {
        isSelected -> StanRed
        isFailed -> StanRed.copy(alpha = 0.55f)
        else -> StanBorder
    }

    val chosenTimer = remember(record.retentionType, record.status) {
        when {
            record.status == ScreenshotStatus.KEEP -> "Kept"
            record.retentionType == "CROP_REPLACED" -> "Replacing"
            record.retentionType == RetentionType.NONE.name -> "No timer"
            else -> RetentionHelper.formatRetentionDisplay(record.retentionType)
        }
    }

    val (countdownText, countdownColor) = when (record.status) {
        ScreenshotStatus.SCHEDULED -> {
            val target = record.scheduledDeletionAt
            if (target == null) {
                "Scheduled" to StanTextSecondary
            } else if (target <= nowMs) {
                "Deleting soon" to StanRedLight
            } else {
                val cd = CountdownHelper.formatCountdown(target, nowMs)
                val soon = CountdownHelper.isExpiringSoon(target, nowMs)
                "Deletes in $cd" to if (soon) StanRedLight else StanTextSecondary
            }
        }
        ScreenshotStatus.WAITING_FOR_USER -> "Choose timer" to StanWarning
        ScreenshotStatus.KEEP -> "Kept forever" to StanSuccess
        ScreenshotStatus.DELETION_FAILED -> "Couldn't delete · tap menu" to StanRedLight
        ScreenshotStatus.DELETED -> "Deleted" to StanTextMuted
        ScreenshotStatus.SKIPPED -> "Skipped" to StanTextSecondary
        else -> "Removed" to StanTextMuted
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .border(if (isSelected) 1.5.dp else 1.dp, borderColor, RoundedCornerShape(18.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("capture_row_${record.id}"),
        color = if (isSelected) StanSurfaceHighlight else StanSurface
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 60dp thumbnail with play badge & duration for videos
            Box(
                modifier = Modifier
                    .size(60.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(StanBackground),
                contentAlignment = Alignment.Center
            ) {
                PrivateThumbnail(
                    uriString = record.mediaStoreUri,
                    isVideo = record.isVideo,
                    isHidden = isPrivacyMode,
                    contentDescription = if (record.isVideo) "Screen recording thumbnail" else "Screenshot thumbnail",
                    eyeIconSize = 18.dp,
                    showEyeIcon = !isSelected,
                    showVideoBadge = !isSelected,
                    showVideoDuration = !isSelected,
                    modifier = Modifier.fillMaxSize()
                )

                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(StanRed.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = record.displayName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = StanTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (record.isVideo) {
                        Surface(
                            color = StanRedContainer,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(0.5.dp, StanRed.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = "Recording",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = StanRedLight,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(3.dp))

                Text(
                    text = countdownText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = countdownColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = "$chosenTimer · ${formatListSize(record.sizeBytes)}",
                    fontSize = 11.sp,
                    color = StanTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (isBulkMode) {
                Box(
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) StanRed else Color.Transparent)
                        .border(1.5.dp, if (isSelected) StanRed else StanBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Selected",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            } else {
                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("row_menu_btn_${record.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Item options",
                            tint = StanTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        modifier = Modifier
                            .background(StanSurfaceHighlight)
                            .border(1.dp, StanBorder, RoundedCornerShape(10.dp))
                    ) {
                        if (record.status != ScreenshotStatus.DELETED) {
                            DropdownMenuItem(
                                text = { Text("Keep", fontSize = 13.sp, color = StanTextPrimary) },
                                leadingIcon = {
                                    Icon(Icons.Default.PushPin, contentDescription = null, tint = StanSuccess, modifier = Modifier.size(16.dp))
                                },
                                onClick = {
                                    showMenu = false
                                    onKeep()
                                }
                            )

                            HorizontalDivider(color = StanBorder.copy(alpha = 0.55f))

                            enabledPresets.forEach { preset ->
                                DropdownMenuItem(
                                    text = { Text("Timer: ${preset.fullDisplay}", fontSize = 13.sp, color = StanTextPrimary) },
                                    leadingIcon = {
                                        Icon(Icons.Default.Schedule, contentDescription = null, tint = StanTextMuted, modifier = Modifier.size(16.dp))
                                    },
                                    onClick = {
                                        showMenu = false
                                        val (ret, ms, key) = preset.resolveRetention()
                                        if (ret == RetentionType.CUSTOM && key != null) {
                                            onCustomRetention(ms, key)
                                        } else {
                                            onSetRetention(ret)
                                        }
                                    }
                                )
                            }

                            HorizontalDivider(color = StanBorder.copy(alpha = 0.55f))

                            DropdownMenuItem(
                                text = { Text("Delete now", fontSize = 13.sp, color = StanRedLight, fontWeight = FontWeight.Bold) },
                                leadingIcon = {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = StanRedLight, modifier = Modifier.size(16.dp))
                                },
                                onClick = {
                                    showMenu = false
                                    onDeleteNow()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatListSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    return if (bytes >= 1024L * 1024L) {
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
