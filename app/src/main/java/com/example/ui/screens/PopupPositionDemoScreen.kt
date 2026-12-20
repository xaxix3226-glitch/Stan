package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.ui.PopupPositionConfig
import com.example.ui.PopupPositionMath
import com.example.ui.PopupPositionPreset
import com.example.ui.PopupSizeMode
import com.example.ui.components.QuickDecisionPopupContent
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedContainer
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import kotlin.math.roundToInt

/**
 * Full-screen interactive placement demo allowing users to drag the real Stan pop-up card
 * onto any safe position on a simulated phone wallpaper, pick Compact/Normal size,
 * see status-bar / gesture-bar / system-screenshot-preview safe zones, and save fractions (0..1).
 */
@Composable
fun PopupPositionDemoScreen(
    initialConfig: PopupPositionConfig,
    onSave: (PopupPositionConfig) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val density = LocalDensity.current
    var fractionX by remember(initialConfig) { mutableFloatStateOf(initialConfig.fractionX) }
    var fractionY by remember(initialConfig) { mutableFloatStateOf(initialConfig.fractionY) }
    var sizeMode by remember(initialConfig) { mutableStateOf(initialConfig.sizeMode) }
    var avoidPreview by remember(initialConfig) { mutableStateOf(initialConfig.avoidSystemScreenshotPreview) }
    var selectedPreset by remember(initialConfig) { mutableStateOf(initialConfig.preset) }

    val demoRecord = remember {
        ScreenshotRecord(
            id = 0L,
            mediaStoreUri = "",
            displayName = "Screenshot_demo.png",
            mimeType = "image/png",
            sizeBytes = 428_000L,
            status = ScreenshotStatus.WAITING_FOR_USER,
            retentionType = RetentionType.NONE.name,
            isLiveDetection = true
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StanBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("popup_position_demo_screen")
    ) {
        // Top header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(StanSurface)
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("position_demo_back_btn")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = StanTextPrimary
                    )
                }
                Column {
                    Text(
                        text = "Adjust pop-up position",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = StanTextPrimary
                    )
                    Text(
                        text = "Drag the card to place it where you like",
                        fontSize = 11.sp,
                        color = StanTextSecondary
                    )
                }
            }

            IconButton(
                onClick = {
                    fractionX = PopupPositionConfig.DEFAULT.fractionX
                    fractionY = PopupPositionConfig.DEFAULT.fractionY
                    sizeMode = PopupPositionConfig.DEFAULT.sizeMode
                    avoidPreview = PopupPositionConfig.DEFAULT.avoidSystemScreenshotPreview
                    selectedPreset = PopupPositionPreset.TOP
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("position_demo_reset_btn")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Reset to default",
                    tint = StanTextSecondary
                )
            }
        }

        // Fake phone wallpaper stage with visible safe zones
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFF151924),
                            Color(0xFF1F1B2E),
                            Color(0xFF2B1C24),
                            Color(0xFF12141B)
                        )
                    )
                )
        ) {
            val containerW = constraints.maxWidth
            val containerH = constraints.maxHeight
            val fakeStatusBarPx = with(density) { 28.dp.roundToPx() }
            val fakeGestureBarPx = with(density) { 26.dp.roundToPx() }
            val edgeMarginPx = with(density) { PopupPositionMath.EDGE_MARGIN_DP.dp.roundToPx() }
            val previewClearancePx = with(density) { PopupPositionMath.SCREENSHOT_PREVIEW_CLEARANCE_DP.dp.roundToPx() }

            var cardWidthPx by remember { mutableIntStateOf((containerW * 0.9f).roundToInt()) }
            var cardHeightPx by remember { mutableIntStateOf(with(density) { 300.dp.roundToPx() }) }

            val layout = PopupPositionMath.computeLayout(
                screenWidthPx = containerW,
                screenHeightPx = containerH,
                topInsetPx = fakeStatusBarPx,
                bottomInsetPx = fakeGestureBarPx,
                cardWidthPx = cardWidthPx,
                cardHeightPx = cardHeightPx,
                fractionX = fractionX,
                fractionY = fractionY,
                avoidSystemScreenshotPreview = avoidPreview,
                screenshotPreviewClearancePx = previewClearancePx,
                edgeMarginPx = edgeMarginPx
            )

            // Fake status bar safe zone
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .align(Alignment.TopCenter)
                    .background(Color.White.copy(alpha = 0.09f))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "9:41 · Status bar safe zone",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                    Text(
                        text = "${(fractionY * 100f).roundToInt()}%",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = StanRedLight
                    )
                }
            }

            // Faint wallpaper app icons for realistic spatial reference
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 56.dp, bottom = 52.dp, start = 24.dp, end = 24.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    repeat(4) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    repeat(4) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                        )
                    }
                }
            }

            // Simulated Android bottom-corner screenshot preview pill when avoidance is enabled
            if (avoidPreview) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 16.dp, bottom = 38.dp)
                        .border(1.dp, StanRedLight.copy(alpha = 0.45f), RoundedCornerShape(14.dp)),
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Black.copy(alpha = 0.55f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 36.dp, height = 54.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = 0.22f))
                        )
                        Column {
                            Text(
                                text = "System preview",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White.copy(alpha = 0.85f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Share,
                                    contentDescription = null,
                                    tint = Color.White.copy(alpha = 0.65f),
                                    modifier = Modifier.size(11.dp)
                                )
                                Text(
                                    text = "Share · Edit",
                                    fontSize = 9.sp,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                            }
                        }
                    }
                }
            }

            // Fake gesture bar safe zone
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .align(Alignment.BottomCenter)
                    .background(Color.White.copy(alpha = 0.09f)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(108.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.45f))
                )
            }

            // Draggable real pop-up card
            Box(
                modifier = Modifier
                    .offset { IntOffset(layout.leftPx, layout.topPx) }
                    .onSizeChanged {
                        if (it.width > 0 && it.height > 0) {
                            cardWidthPx = it.width
                            cardHeightPx = it.height
                        }
                    }
                    .pointerInput(containerW, containerH, cardWidthPx, cardHeightPx, avoidPreview) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val currentLayout = PopupPositionMath.computeLayout(
                                screenWidthPx = containerW,
                                screenHeightPx = containerH,
                                topInsetPx = fakeStatusBarPx,
                                bottomInsetPx = fakeGestureBarPx,
                                cardWidthPx = cardWidthPx,
                                cardHeightPx = cardHeightPx,
                                fractionX = fractionX,
                                fractionY = fractionY,
                                avoidSystemScreenshotPreview = avoidPreview,
                                screenshotPreviewClearancePx = previewClearancePx,
                                edgeMarginPx = edgeMarginPx
                            )
                            val (newFx, newFy) = PopupPositionMath.fractionsFromTopLeft(
                                containerWidthPx = containerW,
                                containerHeightPx = containerH,
                                topInsetPx = fakeStatusBarPx,
                                bottomInsetPx = fakeGestureBarPx,
                                cardWidthPx = cardWidthPx,
                                cardHeightPx = cardHeightPx,
                                leftPx = currentLayout.leftPx + dragAmount.x,
                                topPx = currentLayout.topPx + dragAmount.y,
                                edgeMarginPx = edgeMarginPx
                            )
                            fractionX = newFx
                            fractionY = newFy
                            selectedPreset = PopupPositionPreset.CUSTOM
                        }
                    }
                    .testTag("position_demo_draggable_card")
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    QuickDecisionPopupContent(
                        record = demoRecord,
                        remainingQueueCount = 1,
                        isPrivacyMode = true,
                        allowEdit = true,
                        isOverlay = true,
                        isDemoPreview = true,
                        sizeMode = sizeMode,
                        onApplyDecision = { _, _, _ -> },
                        onDismiss = {}
                    )
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StanRed.copy(alpha = 0.85f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.DragIndicator,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "Drag to move",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // Bottom controls: Size toggle (Compact / Normal) + Preset shortcuts + Reset / Save
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = StanSurface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Size selector + quick preset chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PopupSizeMode.entries.forEach { mode ->
                        val active = sizeMode == mode
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(
                                    1.dp,
                                    if (active) StanRed else StanBorder,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { sizeMode = mode }
                                .testTag("position_size_${mode.key.lowercase()}"),
                            color = if (active) StanRedContainer else StanSurfaceHighlight
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = mode.label,
                                    fontSize = 13.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) StanRedLight else StanTextSecondary
                                )
                            }
                        }
                    }
                }

                // Preset buttons: Top / Center / Bottom
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        PopupPositionPreset.TOP,
                        PopupPositionPreset.CENTER,
                        PopupPositionPreset.BOTTOM
                    ).forEach { preset ->
                        val active = selectedPreset == preset
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, if (active) StanRed else StanBorder, RoundedCornerShape(12.dp))
                                .clickable {
                                    selectedPreset = preset
                                    fractionX = preset.fractionX
                                    fractionY = preset.fractionY
                                }
                                .testTag("position_demo_preset_${preset.key.lowercase()}"),
                            color = if (active) StanRedContainer else StanBackground
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = preset.label,
                                    fontSize = 12.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) StanRedLight else StanTextSecondary
                                )
                            }
                        }
                    }
                }

                // Action row: Reset to default | Save
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            fractionX = PopupPositionConfig.DEFAULT.fractionX
                            fractionY = PopupPositionConfig.DEFAULT.fractionY
                            sizeMode = PopupPositionConfig.DEFAULT.sizeMode
                            avoidPreview = PopupPositionConfig.DEFAULT.avoidSystemScreenshotPreview
                            selectedPreset = PopupPositionPreset.TOP
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("position_demo_reset_text_btn"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, StanBorder),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StanTextPrimary)
                    ) {
                        Text("Reset", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }

                    Button(
                        onClick = {
                            onSave(
                                PopupPositionConfig(
                                    preset = selectedPreset,
                                    fractionX = fractionX,
                                    fractionY = fractionY,
                                    sizeMode = sizeMode,
                                    avoidSystemScreenshotPreview = avoidPreview
                                )
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("position_demo_save_btn"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StanRed,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Save", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
