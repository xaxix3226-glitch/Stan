package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CustomTimeUnit
import com.example.data.PopupPreset
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.StanPreferences
import com.example.data.isMediaStoreVideo
import com.example.ui.EditScreenshotActivity
import com.example.ui.PopupPositionConfig
import com.example.ui.PopupPositionMath
import com.example.ui.PopupSizeMode
import com.example.security.PinLockManager
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import java.util.Locale

@Composable
fun QuickDecisionPopupContent(
    record: ScreenshotRecord?,
    remainingQueueCount: Int,
    isPrivacyMode: Boolean,
    allowEdit: Boolean = false,
    onApplyDecision: (RetentionType, Long?, String?) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    isOverlay: Boolean = false,
    isDemoPreview: Boolean = false,
    sizeMode: PopupSizeMode = PopupSizeMode.NORMAL,
    positionConfig: PopupPositionConfig? = null,
    onCardSizeChanged: ((widthPx: Int, heightPx: Int) -> Unit)? = null
) {
    val context = LocalContext.current
    val stanPrefs = remember { StanPreferences(context) }
    val allPresets by stanPrefs.popupPresetsFlow.collectAsState()
    val savedPositionConfig by stanPrefs.popupPositionFlow.collectAsState()
    val effectivePosition = positionConfig ?: savedPositionConfig
    val effectiveSizeMode = if (isDemoPreview) sizeMode else effectivePosition.sizeMode
    val pinState by PinLockManager.stateFlow.collectAsState()
    val hideThumbnail = isPrivacyMode || pinState.requiresUnlock

    val mainPresets = remember(allPresets) {
        val mains = allPresets.filter { it.isMainSlot }.take(4)
        if (mains.size == 4) mains else listOf(
            PopupPreset(1, 10, CustomTimeUnit.MINUTES, true),
            PopupPreset(2, 1, CustomTimeUnit.HOURS, true),
            PopupPreset(3, 3, CustomTimeUnit.DAYS, true),
            PopupPreset(4, 14, CustomTimeUnit.DAYS, true)
        )
    }

    val enabledExtraPresets = remember(allPresets) {
        allPresets.filter { it.isExtraSlot && it.enabled }.take(4)
    }

    var showingExtraTimers by remember(record?.id, enabledExtraPresets.isEmpty()) {
        mutableStateOf(false)
    }

    val hasExtraTimers = enabledExtraPresets.isNotEmpty()
    val visiblePresets = if (showingExtraTimers && hasExtraTimers) {
        enabledExtraPresets
    } else {
        mainPresets
    }

    // Strictly use MediaStore media type (not filename) for Edit eligibility
    val isVideo = record?.isMediaStoreVideo == true

    val cardContent: @Composable (Modifier) -> Unit = { cardModifier ->
        Surface(
            modifier = cardModifier
                .widthIn(max = effectiveSizeMode.maxWidthDp.dp)
                .fillMaxWidth()
                .onSizeChanged { size ->
                    if (size.width > 0 && size.height > 0) {
                        onCardSizeChanged?.invoke(size.width, size.height)
                    }
                }
                .clip(RoundedCornerShape(22.dp))
                .border(1.dp, StanBorder, RoundedCornerShape(22.dp))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { /* Consume taps inside the card */ }
                )
                .testTag("quick_decision_card"),
            shape = RoundedCornerShape(22.dp),
            color = StanSurface,
            shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        horizontal = effectiveSizeMode.horizontalPaddingDp.dp,
                        vertical = effectiveSizeMode.verticalPaddingDp.dp
                    )
            ) {
                // Header: red dot + "STAN" + close X button (matches v2 PDF page 5)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(StanRed)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "STAN",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.6.sp,
                            color = StanRed,
                            modifier = Modifier.testTag("popup_brand_header")
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("close_decision_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss",
                            tint = StanTextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Title & subtitle (with "N more waiting" in red per PDF page 6)
                Text(
                    text = when {
                        showingExtraTimers && hasExtraTimers -> "More timers"
                        isVideo -> "Screen recording detected"
                        else -> "Screenshot detected"
                    },
                    fontSize = 19.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = StanTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (showingExtraTimers && hasExtraTimers) {
                            "Pick one of your extra timers."
                        } else {
                            "How long should I keep it?"
                        },
                        fontSize = 13.sp,
                        color = StanTextSecondary
                    )
                    if (remainingQueueCount > 1 && !showingExtraTimers) {
                        Text(
                            text = " · ${remainingQueueCount - 1} more waiting",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = StanRedLight
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // File card preview row (matches v2 PDF page 5)
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, StanBorder, RoundedCornerShape(14.dp)),
                    color = StanBackground
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PrivateThumbnail(
                            uriString = record?.mediaStoreUri.orEmpty(),
                            isVideo = isVideo,
                            isHidden = hideThumbnail,
                            contentDescription = if (isVideo) "Screen recording thumbnail" else "Screenshot thumbnail",
                            eyeIconSize = 16.dp,
                            showVideoDuration = isVideo,
                            modifier = Modifier
                                .size(if (effectiveSizeMode.compactScale) 42.dp else 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, StanBorder, RoundedCornerShape(10.dp))
                        )

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = record?.displayName ?: if (isVideo) "Screen recording" else "Screenshot",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = StanTextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (record != null) {
                                Spacer(modifier = Modifier.height(2.dp))
                                val sizeText = formatPopupSize(record.sizeBytes)
                                val kindText = if (isVideo) "Recording" else "Screenshot"
                                Text(
                                    text = "$sizeText · $kindText",
                                    fontSize = 12.sp,
                                    color = StanTextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Section label + 2x2 grid (top row RED filled, bottom row dark per v2 PDF page 5)
                Text(
                    text = if (showingExtraTimers && hasExtraTimers) "EXTRA TIMERS" else "QUICK PRESETS",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.1.sp,
                    color = StanTextMuted,
                    modifier = Modifier.testTag("popup_presets_section_label")
                )

                Spacer(modifier = Modifier.height(8.dp))

                val row1 = visiblePresets.take(2)
                val row2 = visiblePresets.drop(2).take(2)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row1.forEach { preset ->
                        PopupPresetButton(
                            preset = preset,
                            isHighlighted = true,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val (retention, durationMs, customKey) = preset.resolveRetention()
                                Toast.makeText(
                                    context,
                                    "Delete after ${preset.buttonLabel}",
                                    Toast.LENGTH_SHORT
                                ).show()
                                onApplyDecision(retention, durationMs, customKey)
                            }
                        )
                    }
                    if (row1.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }

                if (row2.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row2.forEach { preset ->
                            PopupPresetButton(
                                preset = preset,
                                isHighlighted = false,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val (retention, durationMs, customKey) = preset.resolveRetention()
                                    Toast.makeText(
                                        context,
                                        "Delete after ${preset.buttonLabel}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    onApplyDecision(retention, durationMs, customKey)
                                }
                            )
                        }
                        if (row2.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }

                // Full-width "MORE TIMERS" / "‹ BACK" toggle (hidden when all Extra slots are off)
                if (hasExtraTimers) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = { showingExtraTimers = !showingExtraTimers },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag(if (showingExtraTimers) "popup_back_timers_btn" else "popup_more_timers_btn"),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = StanSurfaceHighlight,
                            contentColor = StanTextPrimary
                        ),
                        border = BorderStroke(1.dp, StanBorder)
                    ) {
                        if (showingExtraTimers) {
                            Text(
                                text = "‹ BACK",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                letterSpacing = 0.6.sp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                tint = StanTextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "MORE TIMERS",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                letterSpacing = 0.6.sp
                            )
                        }
                    }
                }

                if (!showingExtraTimers) {
                    Spacer(modifier = Modifier.height(10.dp))

                    // Bottom row: "KEEP" and optional "EDIT".
                    // - Live screenshot (allowEdit = true): EDIT enabled, launches EditScreenshotActivity via ONE guarded function.
                    // - Video (isVideo = true): EDIT shown disabled/greyed out per v2 PDF page 5 & Rule 2.
                    // - Non-live screenshot (allowEdit = false): EDIT hidden per Rule 3 & implementation notes.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                Toast.makeText(context, "Kept", Toast.LENGTH_SHORT).show()
                                onApplyDecision(RetentionType.KEEP, null, null)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("popup_keep_btn"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = StanSurfaceHighlight,
                                contentColor = StanTextPrimary
                            ),
                            border = BorderStroke(1.dp, StanBorder)
                        ) {
                            Text(
                                text = "KEEP",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                letterSpacing = 0.6.sp,
                                maxLines = 1
                            )
                        }

                        if (record != null && (isVideo || allowEdit)) {
                            val editEnabled = !isVideo && allowEdit
                            OutlinedButton(
                                onClick = {
                                    EditScreenshotActivity.openFromLivePopup(
                                        context = context,
                                        record = record,
                                        allowEdit = allowEdit,
                                        isOverlay = isOverlay
                                    )
                                },
                                enabled = editEnabled,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("popup_edit_btn"),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (editEnabled) StanSurfaceHighlight else StanBackground,
                                    contentColor = if (editEnabled) StanTextPrimary else StanTextMuted,
                                    disabledContainerColor = StanBackground,
                                    disabledContentColor = StanTextMuted.copy(alpha = 0.45f)
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (editEnabled) StanBorder else StanBorder.copy(alpha = 0.45f)
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = if (editEnabled) "Edit screenshot" else "Edit unavailable for videos",
                                    tint = if (editEnabled) StanTextPrimary else StanTextMuted.copy(alpha = 0.45f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "EDIT",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    letterSpacing = 0.6.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (isOverlay || isDemoPreview) {
        Box(modifier = modifier.wrapContentSize()) {
            cardContent(Modifier)
        }
    } else {
        val density = LocalDensity.current
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            val containerW = constraints.maxWidth
            val containerH = constraints.maxHeight
            val edgeMarginPx = with(density) { PopupPositionMath.EDGE_MARGIN_DP.dp.roundToPx() }
            val clearancePx = with(density) { PopupPositionMath.SCREENSHOT_PREVIEW_CLEARANCE_DP.dp.roundToPx() }
            var cardW by remember { mutableIntStateOf(containerW) }
            var cardH by remember { mutableIntStateOf(with(density) { 320.dp.roundToPx() }) }
            val layout = PopupPositionMath.computeLayout(
                screenWidthPx = containerW,
                screenHeightPx = containerH,
                topInsetPx = 0,
                bottomInsetPx = 0,
                cardWidthPx = cardW,
                cardHeightPx = cardH,
                fractionX = effectivePosition.fractionX,
                fractionY = effectivePosition.fractionY,
                avoidSystemScreenshotPreview = effectivePosition.avoidSystemScreenshotPreview,
                screenshotPreviewClearancePx = clearancePx,
                edgeMarginPx = edgeMarginPx
            )
            cardContent(
                Modifier
                    .offset { IntOffset(layout.leftPx, layout.topPx) }
                    .onSizeChanged {
                        if (it.width > 0 && it.height > 0) {
                            cardW = it.width
                            cardH = it.height
                        }
                    }
            )
        }
    }
}

@Composable
private fun PopupPresetButton(
    preset: PopupPreset,
    isHighlighted: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    if (isHighlighted) {
        Button(
            onClick = onClick,
            modifier = modifier
                .heightIn(min = 48.dp)
                .testTag("popup_preset_slot_${preset.slot}"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = StanRed,
                contentColor = Color.White
            )
        ) {
            Text(
                text = preset.buttonLabel,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        Surface(
            modifier = modifier
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(1.dp, StanBorder, RoundedCornerShape(14.dp))
                .clickable(onClick = onClick)
                .testTag("popup_preset_slot_${preset.slot}"),
            color = StanSurfaceHighlight
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
            ) {
                Text(
                    text = preset.buttonLabel,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = StanTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun formatPopupSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    return if (bytes >= 1024L * 1024L) {
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
