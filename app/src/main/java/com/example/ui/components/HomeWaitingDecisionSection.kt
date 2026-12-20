package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.CustomTimeUnit
import com.example.data.HomeWaitingItemsMode
import com.example.data.PopupPreset
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.canOfferEditInPopup
import com.example.data.isMediaStoreVideo
import com.example.security.PinLockManager
import com.example.ui.EditScreenshotActivity
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanSurfaceVariant
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import com.example.ui.theme.StanWarning

/**
 * Pure visibility & copy logic for the collapsible Home "waiting for your decision" bar.
 */
object HomeWaitingBarLogic {

    fun filterWaiting(records: List<ScreenshotRecord>): List<ScreenshotRecord> {
        return records
            .filter { it.status == ScreenshotStatus.WAITING_FOR_USER }
            .sortedByDescending { it.detectedAt }
    }

    fun shouldShowBar(waitingCount: Int, mode: HomeWaitingItemsMode): Boolean {
        return mode == HomeWaitingItemsMode.ONLY_WHEN_ITEMS && waitingCount > 0
    }

    fun formatBarLabel(waitingCount: Int): String {
        return "$waitingCount waiting for your decision"
    }

    fun formatTimeSince(detectedAtMs: Long, nowMs: Long): String {
        val elapsedMs = (nowMs - detectedAtMs).coerceAtLeast(0L)
        val minutes = elapsedMs / 60_000L
        val hours = minutes / 60L
        val days = hours / 24L
        return when {
            minutes < 1L -> "Just now"
            minutes < 60L -> "${minutes}m ago"
            hours < 24L -> "${hours}h ago"
            else -> "${days}d ago"
        }
    }

    data class BarState(
        val waitingCount: Int = 0,
        val mode: HomeWaitingItemsMode = HomeWaitingItemsMode.ONLY_WHEN_ITEMS,
        val isExpanded: Boolean = false,
        val pulseNonce: Int = 0
    ) {
        val isVisible: Boolean
            get() = shouldShowBar(waitingCount, mode)

        fun onToggleExpand(): BarState {
            if (!isVisible) return copy(isExpanded = false)
            return copy(isExpanded = !isExpanded)
        }

        fun onAppBackgrounded(): BarState = copy(isExpanded = false)

        fun onWaitingCountChanged(newCount: Int): BarState {
            if (newCount <= 0) {
                return copy(waitingCount = 0, isExpanded = false)
            }
            val shouldPulse = !isExpanded && newCount > waitingCount && mode == HomeWaitingItemsMode.ONLY_WHEN_ITEMS
            return copy(
                waitingCount = newCount,
                pulseNonce = if (shouldPulse) pulseNonce + 1 else pulseNonce
            )
        }

        fun onModeChanged(newMode: HomeWaitingItemsMode): BarState {
            return copy(
                mode = newMode,
                isExpanded = if (newMode == HomeWaitingItemsMode.NEVER_ON_HOME) false else isExpanded
            )
        }
    }
}

@Composable
fun HomeWaitingDecisionSection(
    waitingRecords: List<ScreenshotRecord>,
    popupPresets: List<PopupPreset>,
    isPrivacyMode: Boolean,
    isExpanded: Boolean,
    nowMs: Long,
    onToggleExpand: () -> Unit,
    onApplyDecision: (Long, RetentionType, Long?, String?) -> Unit,
    onRequirePinUnlock: (() -> Unit) -> Unit = { action -> action() },
    modifier: Modifier = Modifier
) {
    if (waitingRecords.isEmpty()) return

    val context = LocalContext.current
    val pinState by PinLockManager.stateFlow.collectAsState()
    val pinLocked = pinState.requiresUnlock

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

    // Subtle single pulse when new waiting items arrive while collapsed (never auto-expands)
    var previousCount by remember { mutableIntStateOf(waitingRecords.size) }
    val pulseScale = remember { Animatable(1f) }

    LaunchedEffect(waitingRecords.size, isExpanded) {
        if (!isExpanded && waitingRecords.size > previousCount) {
            pulseScale.snapTo(1f)
            pulseScale.animateTo(1.022f, animationSpec = tween(durationMillis = 160))
            pulseScale.animateTo(1f, animationSpec = tween(durationMillis = 260))
        }
        previousCount = waitingRecords.size
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_waiting_decision_section")
    ) {
        // One slim collapsed bar — no thumbnails, no file names, no list while collapsed
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = pulseScale.value
                    scaleY = pulseScale.value
                }
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, StanWarning.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                .clickable(onClick = onToggleExpand)
                .heightIn(min = 48.dp)
                .testTag("home_waiting_decision_bar"),
            color = StanSurfaceVariant,
            shape = RoundedCornerShape(16.dp)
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
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(StanWarning)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = HomeWaitingBarLogic.formatBarLabel(waitingRecords.size),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = StanTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("home_waiting_bar_text")
                    )
                }
                Icon(
                    imageVector = if (isExpanded) {
                        Icons.Default.KeyboardArrowDown
                    } else {
                        Icons.AutoMirrored.Filled.KeyboardArrowRight
                    },
                    contentDescription = if (isExpanded) "Collapse waiting items" else "Expand waiting items",
                    tint = StanWarning,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Smooth in-place expansion
        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(animationSpec = tween(220)) + fadeIn(animationSpec = tween(180)),
            exit = shrinkVertically(animationSpec = tween(180)) + fadeOut(animationSpec = tween(140))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .testTag("home_waiting_expanded_list"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                waitingRecords.forEach { record ->
                    WaitingDecisionItemCard(
                        record = record,
                        mainPresets = mainPresets,
                        enabledExtraPresets = enabledExtraPresets,
                        isPrivacyMode = isPrivacyMode,
                        pinLocked = pinLocked,
                        nowMs = nowMs,
                        onApplyDecision = { retention, customMs, customKey ->
                            onApplyDecision(record.id, retention, customMs, customKey)
                        },
                        onEditClick = {
                            EditScreenshotActivity.openFromLivePopup(
                                context = context,
                                record = record,
                                allowEdit = true,
                                isOverlay = false
                            )
                        },
                        onRequirePinUnlock = onRequirePinUnlock
                    )
                }
            }
        }
    }
}

@Composable
private fun WaitingDecisionItemCard(
    record: ScreenshotRecord,
    mainPresets: List<PopupPreset>,
    enabledExtraPresets: List<PopupPreset>,
    isPrivacyMode: Boolean,
    pinLocked: Boolean,
    nowMs: Long,
    onApplyDecision: (RetentionType, Long?, String?) -> Unit,
    onEditClick: () -> Unit,
    onRequirePinUnlock: (() -> Unit) -> Unit
) {
    val context = LocalContext.current
    val isVideo = record.isMediaStoreVideo
    val allowEdit = canOfferEditInPopup(record = record, isLiveDetection = record.isLiveDetection)
    var showingExtra by remember(record.id, enabledExtraPresets.isEmpty()) { mutableStateOf(false) }
    var isPeeking by remember(record.id) { mutableStateOf(false) }

    val hidePreview = pinLocked || (isPrivacyMode && !isPeeking)
    val visiblePresets = if (showingExtra && enabledExtraPresets.isNotEmpty()) {
        enabledExtraPresets
    } else {
        mainPresets
    }
    val hasExtra = enabledExtraPresets.isNotEmpty()

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("waiting_item_card_${record.id}"),
        color = StanSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, StanBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top metadata row: type icon, time since detected, and hold-to-peek privacy thumbnail
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(StanBackground)
                        .border(1.dp, StanBorder, RoundedCornerShape(12.dp))
                        .then(
                            if (pinLocked) {
                                Modifier.clickable { onRequirePinUnlock { } }
                            } else if (isPrivacyMode) {
                                Modifier.pointerInput(record.id, isPrivacyMode) {
                                    awaitEachGesture {
                                        awaitFirstDown(requireUnconsumed = false)
                                        if (PinLockManager.requiresUnlock(context)) {
                                            onRequirePinUnlock { }
                                            waitForUpOrCancellation()
                                        } else {
                                            isPeeking = true
                                            try {
                                                waitForUpOrCancellation()
                                            } finally {
                                                isPeeking = false
                                            }
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            }
                        )
                        .testTag("waiting_item_thumb_${record.id}"),
                    contentAlignment = Alignment.Center
                ) {
                    if (hidePreview) {
                        PrivateThumbnail(
                            uriString = record.mediaStoreUri,
                            isVideo = isVideo,
                            isHidden = true,
                            contentDescription = if (pinLocked) "Locked behind PIN" else "Hold to peek",
                            thumbnailSizePx = 128,
                            eyeIconSize = 18.dp,
                            scrimAlpha = 0.45f,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else if (!isVideo) {
                        AsyncImage(
                            model = record.mediaStoreUri,
                            contentDescription = "Screenshot preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        PrivateThumbnail(
                            uriString = record.mediaStoreUri,
                            isVideo = true,
                            isHidden = false,
                            contentDescription = "Screen recording preview",
                            thumbnailSizePx = 192,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (isVideo) Icons.Default.Videocam else Icons.Default.Image,
                            contentDescription = if (isVideo) "Screen recording" else "Screenshot",
                            tint = StanRedLight,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isVideo) "Screen recording" else "Screenshot",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = StanTextPrimary
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(HomeWaitingBarLogic.formatTimeSince(record.detectedAt, nowMs))
                            if (pinLocked) {
                                append(" · Tap thumbnail to unlock")
                            } else if (isPrivacyMode) {
                                append(" · Hold thumbnail to peek")
                            }
                        },
                        fontSize = 11.sp,
                        color = StanTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (pinLocked) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "PIN protected",
                        tint = StanTextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                } else if (isPrivacyMode) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = "Hold to peek",
                        tint = StanTextMuted,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            // 2x2 Timer grid (4 Main, or Extra when MORE TIMERS is tapped)
            val row1 = visiblePresets.take(2)
            val row2 = visiblePresets.drop(2).take(2)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row1.forEach { preset ->
                        WaitingTimerButton(
                            label = preset.buttonLabel,
                            isPrimary = !showingExtra,
                            modifier = Modifier.weight(1f),
                            testTag = "waiting_timer_${record.id}_${preset.slot}",
                            onClick = {
                                val (ret, ms, key) = preset.resolveRetention()
                                onApplyDecision(ret, ms, key)
                            }
                        )
                    }
                    if (row1.size == 1) Spacer(modifier = Modifier.weight(1f))
                }

                if (row2.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        row2.forEach { preset ->
                            WaitingTimerButton(
                                label = preset.buttonLabel,
                                isPrimary = false,
                                modifier = Modifier.weight(1f),
                                testTag = "waiting_timer_${record.id}_${preset.slot}",
                                onClick = {
                                    val (ret, ms, key) = preset.resolveRetention()
                                    onApplyDecision(ret, ms, key)
                                }
                            )
                        }
                        if (row2.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            // MORE TIMERS / < BACK
            if (hasExtra) {
                OutlinedButton(
                    onClick = { showingExtra = !showingExtra },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("waiting_more_timers_${record.id}"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, StanBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = StanSurfaceHighlight,
                        contentColor = StanTextPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    if (showingExtra) {
                        Text("‹ BACK", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = StanRedLight,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("MORE TIMERS", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // Bottom row: KEEP + optional EDIT (live screenshots only)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onApplyDecision(RetentionType.KEEP, null, null) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("waiting_keep_${record.id}"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, StanBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = StanBackground,
                        contentColor = StanTextPrimary
                    )
                ) {
                    Text("KEEP", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                if (allowEdit) {
                    OutlinedButton(
                        onClick = onEditClick,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("waiting_edit_${record.id}"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, StanBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = StanBackground,
                            contentColor = StanTextPrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("EDIT", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun WaitingTimerButton(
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
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = StanRed,
                contentColor = Color.White
            )
        ) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier
                .heightIn(min = 48.dp)
                .testTag(testTag),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            border = BorderStroke(1.dp, StanBorder),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = StanSurfaceHighlight,
                contentColor = StanTextPrimary
            )
        ) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}
