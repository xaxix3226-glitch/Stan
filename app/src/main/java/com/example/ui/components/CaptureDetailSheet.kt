package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.CustomTimeUnit
import com.example.data.PopupPreset
import com.example.data.RetentionHelper
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.isVideo
import com.example.security.PinLockManager
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedContainer
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanSurfaceVariant
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptureDetailSheet(
    selectedRecords: List<ScreenshotRecord>,
    popupPresets: List<PopupPreset>,
    isPrivacyMode: Boolean,
    onApplyPreset: (RetentionType, Long?, String?) -> Unit,
    onApplyCustom: (Long, String) -> Unit,
    onKeep: () -> Unit,
    onDeleteNow: () -> Unit,
    onDismiss: () -> Unit,
    onRequirePinUnlock: (() -> Unit) -> Unit = { action -> action() }
) {
    if (selectedRecords.isEmpty()) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pinState by PinLockManager.stateFlow.collectAsState()
    val pinLocked = pinState.requiresUnlock
    val isBatch = selectedRecords.size > 1
    val primary = selectedRecords.first()
    val allDeleted = selectedRecords.all { it.status == ScreenshotStatus.DELETED }

    val mainPresets = remember(popupPresets) {
        val mains = popupPresets.filter { it.isMainSlot }.take(4)
        if (mains.size == 4) mains else listOf(
            PopupPreset(1, 10, CustomTimeUnit.MINUTES, true),
            PopupPreset(2, 1, CustomTimeUnit.HOURS, true),
            PopupPreset(3, 3, CustomTimeUnit.DAYS, true),
            PopupPreset(4, 14, CustomTimeUnit.DAYS, true)
        )
    }
    val enabledExtraPresets = remember(popupPresets) {
        popupPresets.filter { it.isExtraSlot && it.enabled }.take(4)
    }
    var showingExtraPresets by remember(enabledExtraPresets.isEmpty()) { mutableStateOf(false) }
    val visiblePresets = if (showingExtraPresets && enabledExtraPresets.isNotEmpty()) {
        enabledExtraPresets
    } else {
        mainPresets
    }

    var customAmount by remember { mutableLongStateOf(20L) }
    var customUnit by remember { mutableStateOf(CustomTimeUnit.MINUTES) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = StanSurface,
        contentColor = StanTextPrimary,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.testTag("capture_detail_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            // Large Preview with Hold-to-peek
            if (!isBatch) {
                var isPeeking by remember(primary.id) { mutableStateOf(false) }
                val effectivelyHidden = pinLocked || (isPrivacyMode && !isPeeking)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(StanBackground)
                        .border(1.dp, StanBorder, RoundedCornerShape(18.dp))
                        .then(
                            if (pinLocked) {
                                Modifier.clickable { onRequirePinUnlock { } }
                            } else {
                                Modifier.pointerInput(primary.id, isPrivacyMode) {
                                    if (!isPrivacyMode) return@pointerInput
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        isPeeking = true
                                        try {
                                            waitForUpOrCancellation()
                                        } finally {
                                            isPeeking = false
                                        }
                                    }
                                }
                            }
                        )
                        .testTag("sheet_large_preview"),
                    contentAlignment = Alignment.Center
                ) {
                    if (effectivelyHidden) {
                        PrivateThumbnail(
                            uriString = primary.mediaStoreUri,
                            isVideo = primary.isVideo,
                            isHidden = true,
                            contentDescription = if (pinLocked) "Preview locked behind PIN" else "Preview hidden",
                            eyeIconSize = 28.dp,
                            scrimAlpha = 0.45f,
                            modifier = Modifier.fillMaxSize()
                        )

                        Surface(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp),
                            shape = RoundedCornerShape(20.dp),
                            color = Color.Black.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (pinLocked) Icons.Default.Lock else Icons.Default.Visibility,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.9f),
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (pinLocked) "Tap to unlock with PIN" else "Hold to peek",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.92f)
                                )
                            }
                        }
                    } else {
                        PrivateThumbnail(
                            uriString = primary.mediaStoreUri,
                            isVideo = primary.isVideo,
                            isHidden = false,
                            contentDescription = if (primary.isVideo) "Screen recording preview" else "Screenshot preview",
                            thumbnailSizePx = 720,
                            eyeIconSize = 28.dp,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (!primary.isVideo) {
                            AsyncImage(
                                model = primary.mediaStoreUri,
                                contentDescription = "Screenshot preview",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = if (primary.isVideo) "Screen recording" else "Screenshot",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = StanTextPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${primary.displayName} · ${formatSizeLabel(primary.sizeBytes)}",
                    fontSize = 12.sp,
                    color = StanTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (primary.status == ScreenshotStatus.DELETION_FAILED) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        color = StanRedContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, StanRed.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = primary.failureReason ?: "Couldn't delete automatically. Tap Delete now to confirm removal.",
                            fontSize = 12.sp,
                            color = StanRedLight,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            } else {
                // Multi-select batch preview strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    selectedRecords.take(8).forEach { rec ->
                        PrivateThumbnail(
                            uriString = rec.mediaStoreUri,
                            isVideo = rec.isVideo,
                            isHidden = isPrivacyMode,
                            contentDescription = rec.displayName,
                            eyeIconSize = 18.dp,
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, StanBorder, RoundedCornerShape(14.dp))
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "${selectedRecords.size} captures selected",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = StanTextPrimary
                )
                Text(
                    text = "Choose a timer, Keep, or Delete now for all selected items.",
                    fontSize = 12.sp,
                    color = StanTextSecondary,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            if (allDeleted) {
                Surface(
                    color = StanSurfaceVariant,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, StanBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Already deleted from device storage.",
                        fontSize = 13.sp,
                        color = StanTextSecondary,
                        modifier = Modifier.padding(16.dp)
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, StanBorder),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = StanTextPrimary)
                ) {
                    Text("Close", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            } else {
                // Quick-timer presets (4 Main, or enabled Extra via MORE TIMERS / BACK)
                Text(
                    text = if (showingExtraPresets && enabledExtraPresets.isNotEmpty()) "EXTRA TIMERS" else "QUICK TIMERS",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    color = StanTextMuted
                )

                Spacer(modifier = Modifier.height(10.dp))

                val row1 = visiblePresets.take(2)
                val row2 = visiblePresets.drop(2).take(2)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    row1.forEachIndexed { idx, preset ->
                        SheetPresetButton(
                            label = preset.buttonLabel,
                            isPrimary = !showingExtraPresets && idx < 2,
                            modifier = Modifier.weight(1f),
                            testTag = "sheet_preset_${preset.slot}_btn",
                            onClick = {
                                val (ret, ms, key) = preset.resolveRetention()
                                onApplyPreset(ret, ms, key)
                            }
                        )
                    }
                    if (row1.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                if (row2.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row2.forEach { preset ->
                            SheetPresetButton(
                                label = preset.buttonLabel,
                                isPrimary = false,
                                modifier = Modifier.weight(1f),
                                testTag = "sheet_preset_${preset.slot}_btn",
                                onClick = {
                                    val (ret, ms, key) = preset.resolveRetention()
                                    onApplyPreset(ret, ms, key)
                                }
                            )
                        }
                        if (row2.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }

                if (enabledExtraPresets.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { showingExtraPresets = !showingExtraPresets },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag(if (showingExtraPresets) "sheet_back_timers_btn" else "sheet_more_timers_btn"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = StanSurfaceHighlight,
                            contentColor = StanTextPrimary
                        ),
                        border = BorderStroke(1.dp, StanBorder)
                    ) {
                        if (showingExtraPresets) {
                            Text("‹ BACK", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        } else {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = StanRedLight,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("MORE TIMERS", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Custom (+/- steppers and unit chips, no keyboard)
                Surface(
                    color = StanSurfaceVariant,
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, StanBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Schedule,
                                    contentDescription = null,
                                    tint = StanRedLight,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Custom timer",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StanTextPrimary
                                )
                            }
                            Text(
                                text = "Deletes in $customAmount ${if (customAmount == 1L) customUnit.singular.lowercase() else customUnit.label.lowercase()}",
                                fontSize = 11.sp,
                                color = StanRedLight,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Stepper row (no keyboard)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { customAmount = (customAmount - 1L).coerceAtLeast(1L) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("sheet_custom_dec_btn"),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(0.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = StanSurfaceHighlight,
                                    contentColor = StanTextPrimary
                                ),
                                border = BorderStroke(1.dp, StanBorder)
                            ) {
                                Icon(Icons.Default.Remove, contentDescription = "Decrease amount", modifier = Modifier.size(20.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(StanSurface)
                                    .border(1.dp, StanBorder, RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "$customAmount ${if (customAmount == 1L) customUnit.singular else customUnit.label}",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = StanTextPrimary,
                                    modifier = Modifier.testTag("sheet_custom_value_text")
                                )
                            }

                            OutlinedButton(
                                onClick = { customAmount = (customAmount + 1L).coerceAtMost(365L) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("sheet_custom_inc_btn"),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(0.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = StanSurfaceHighlight,
                                    contentColor = StanTextPrimary
                                ),
                                border = BorderStroke(1.dp, StanBorder)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Increase amount", modifier = Modifier.size(20.dp))
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        // Unit chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CustomTimeUnit.entries.forEach { unit ->
                                val selected = customUnit == unit
                                Surface(
                                    modifier = Modifier
                                        .heightIn(min = 40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(
                                            1.dp,
                                            if (selected) StanRed else StanBorder,
                                            RoundedCornerShape(12.dp)
                                        )
                                        .clickable { customUnit = unit }
                                        .testTag("sheet_unit_${unit.name.lowercase()}"),
                                    color = if (selected) StanRedContainer else StanSurface
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                    ) {
                                        Text(
                                            text = unit.label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) StanRedLight else StanTextSecondary
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Button(
                            onClick = {
                                val ms = customUnit.toMillis(customAmount)
                                val key = RetentionHelper.makeCustomKey(customAmount, customUnit)
                                onApplyCustom(ms, key)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("sheet_apply_custom_btn"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StanSurfaceHighlight,
                                contentColor = StanTextPrimary
                            ),
                            border = BorderStroke(1.dp, StanBorder)
                        ) {
                            Text(
                                text = "Apply custom timer",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Keep & Delete now
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onKeep,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .testTag("sheet_keep_btn"),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, StanBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StanTextPrimary)
                    ) {
                        Text(
                            text = "Keep",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Button(
                        onClick = onDeleteNow,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .testTag("sheet_delete_now_btn"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StanRed,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Delete now",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetPresetButton(
    label: String,
    isPrimary: Boolean,
    modifier: Modifier = Modifier,
    testTag: String,
    onClick: () -> Unit
) {
    if (isPrimary) {
        Button(
            onClick = onClick,
            modifier = modifier
                .heightIn(min = 48.dp)
                .testTag(testTag),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = StanRed,
                contentColor = Color.White
            )
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier
                .heightIn(min = 48.dp)
                .testTag(testTag),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = StanSurfaceHighlight,
                contentColor = StanTextPrimary
            ),
            border = BorderStroke(1.dp, StanBorder)
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

private fun formatSizeLabel(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    return if (bytes >= 1024L * 1024L) {
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
