package com.example.ui.screens

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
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
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import com.example.data.PopupPreset
import com.example.data.RetentionHelper
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.isVideo
import com.example.security.PinLockManager
import com.example.ui.components.PrivateThumbnail
import com.example.ui.theme.StanBorder
import com.example.ui.theme.StanRed
import com.example.ui.theme.StanRedLight
import com.example.ui.theme.StanSuccess
import com.example.ui.theme.StanSurface
import com.example.ui.theme.StanSurfaceHighlight
import com.example.ui.theme.StanTextMuted
import com.example.ui.theme.StanTextPrimary
import com.example.ui.theme.StanTextSecondary
import java.util.Locale

@Composable
fun CaptureViewerScreen(
    record: ScreenshotRecord,
    popupPresets: List<PopupPreset>,
    isPrivacyMode: Boolean,
    onTogglePrivacyMode: () -> Unit,
    onSetRetention: (Long, RetentionType) -> Unit,
    onCustomRetention: (Long, Long, String) -> Unit,
    onKeep: (Long) -> Unit,
    onDeleteNow: (ScreenshotRecord) -> Unit,
    onBack: () -> Unit,
    onRequirePinUnlock: (() -> Unit) -> Unit = { action -> action() }
) {
    val context = LocalContext.current
    val pinState by PinLockManager.stateFlow.collectAsState()
    val pinLocked = pinState.requiresUnlock

    var showMenu by remember { mutableStateOf(false) }
    var isPeeking by remember(record.id) { mutableStateOf(false) }
    var allowVideoPlaybackWhileHidden by remember(record.id) { mutableStateOf(false) }

    val enabledPresets = remember(popupPresets) {
        popupPresets.filter { it.isMainSlot || it.enabled }
    }

    val exitViewer: () -> Unit = {
        PinLockManager.consumeSingleActionIfAlwaysAsk()
        onBack()
    }

    BackHandler { exitViewer() }

    val isProtected = isPrivacyMode || pinLocked
    val effectivelyHidden = pinLocked || (isPrivacyMode && !isPeeking && !(record.isVideo && allowVideoPlaybackWhileHidden))

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("capture_viewer_screen")
    ) {
        // Top overlay bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.78f))
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = exitViewer,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("viewer_back_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.displayName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sizeLabel = formatViewerSize(record.sizeBytes)
                val timerLabel = if (record.status == ScreenshotStatus.KEEP) {
                    "Kept"
                } else {
                    RetentionHelper.formatRetentionDisplay(record.retentionType)
                }
                Text(
                    text = "$timerLabel · $sizeLabel",
                    fontSize = 11.sp,
                    color = StanTextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            IconButton(
                onClick = {
                    if (pinLocked) {
                        onRequirePinUnlock { onTogglePrivacyMode() }
                    } else {
                        onTogglePrivacyMode()
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("viewer_privacy_toggle_btn")
            ) {
                Icon(
                    imageVector = if (isProtected) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = if (isProtected) "Show previews" else "Hide previews",
                    tint = if (isProtected) StanRedLight else Color.White
                )
            }

            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("viewer_menu_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "More actions",
                        tint = Color.White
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
                                onKeep(record.id)
                            }
                        )

                        HorizontalDivider(color = StanBorder.copy(alpha = 0.6f))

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
                                        onCustomRetention(record.id, ms, key)
                                    } else {
                                        onSetRetention(record.id, ret)
                                    }
                                }
                            )
                        }

                        HorizontalDivider(color = StanBorder.copy(alpha = 0.6f))

                        DropdownMenuItem(
                            text = { Text("Delete now", fontSize = 13.sp, color = StanRedLight, fontWeight = FontWeight.Bold) },
                            leadingIcon = {
                                Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = StanRedLight, modifier = Modifier.size(16.dp))
                            },
                            onClick = {
                                showMenu = false
                                onDeleteNow(record)
                                exitViewer()
                            }
                        )
                    }
                }
            }
        }

        // Main viewer surface
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            if (record.isVideo) {
                VideoViewerContent(
                    record = record,
                    isPrivacyMode = isPrivacyMode,
                    pinLocked = pinLocked,
                    isHidden = effectivelyHidden,
                    onPeekChange = { next ->
                        if (next && PinLockManager.requiresUnlock(context)) {
                            onRequirePinUnlock { }
                        } else {
                            isPeeking = next
                        }
                    },
                    onPlayVideoUnmasked = {
                        onRequirePinUnlock {
                            allowVideoPlaybackWhileHidden = true
                        }
                    }
                )
            } else {
                ImageViewerContent(
                    record = record,
                    isPrivacyMode = isPrivacyMode,
                    pinLocked = pinLocked,
                    isPeeking = isPeeking,
                    onPeekChange = { next ->
                        if (next && PinLockManager.requiresUnlock(context)) {
                            onRequirePinUnlock { }
                        } else {
                            isPeeking = next
                        }
                    },
                    onUnlockRequest = { onRequirePinUnlock { } }
                )
            }
        }
    }
}

@Composable
private fun ImageViewerContent(
    record: ScreenshotRecord,
    isPrivacyMode: Boolean,
    pinLocked: Boolean,
    isPeeking: Boolean,
    onPeekChange: (Boolean) -> Unit,
    onUnlockRequest: () -> Unit
) {
    var scale by remember(record.id) { mutableFloatStateOf(1f) }
    var offset by remember(record.id) { mutableStateOf(Offset.Zero) }

    val showPixelated = pinLocked || (isPrivacyMode && !isPeeking)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (pinLocked) {
                    Modifier.pointerInput(record.id, pinLocked) {
                        detectTapGestures(onTap = { onUnlockRequest() })
                    }
                } else if (isPrivacyMode) {
                    Modifier.pointerInput(record.id, isPrivacyMode) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            onPeekChange(true)
                            try {
                                waitForUpOrCancellation()
                            } finally {
                                onPeekChange(false)
                            }
                        }
                    }
                } else {
                    Modifier
                        .pointerInput(record.id) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.05f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                }
                            )
                        }
                        .pointerInput(record.id) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(1f, 5f)
                                val maxX = (size.width * (newScale - 1f)) / 2f
                                val maxY = (size.height * (newScale - 1f)) / 2f
                                scale = newScale
                                offset = if (newScale > 1f) {
                                    Offset(
                                        x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                        y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                    )
                                } else {
                                    Offset.Zero
                                }
                            }
                        }
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        if (showPixelated) {
            PrivateThumbnail(
                uriString = record.mediaStoreUri,
                isVideo = false,
                isHidden = true,
                contentDescription = "Preview hidden — hold to peek",
                thumbnailSizePx = 256,
                eyeIconSize = 36.dp,
                scrimAlpha = 0.45f,
                modifier = Modifier.fillMaxSize()
            )
            HoldToPeekPill(
                label = if (pinLocked) "Tap to unlock with PIN" else "Hold to peek",
                isLocked = pinLocked,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp)
            )
        } else {
            AsyncImage(
                model = record.mediaStoreUri,
                contentDescription = record.displayName,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    }
            )
        }
    }
}

@Composable
private fun VideoViewerContent(
    record: ScreenshotRecord,
    isPrivacyMode: Boolean,
    pinLocked: Boolean,
    isHidden: Boolean,
    onPeekChange: (Boolean) -> Unit,
    onPlayVideoUnmasked: () -> Unit
) {
    var playbackError by remember(record.id) { mutableStateOf<String?>(null) }

    if (isHidden) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(record.id, isPrivacyMode, pinLocked) {
                    if (pinLocked) {
                        detectTapGestures(onTap = { onPlayVideoUnmasked() })
                    } else {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            onPeekChange(true)
                            try {
                                waitForUpOrCancellation()
                            } finally {
                                onPeekChange(false)
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            PrivateThumbnail(
                uriString = record.mediaStoreUri,
                isVideo = true,
                isHidden = true,
                contentDescription = if (pinLocked) "Video locked behind PIN" else "Video preview hidden — hold to peek",
                thumbnailSizePx = 256,
                eyeIconSize = 36.dp,
                showVideoDuration = true,
                scrimAlpha = 0.45f,
                modifier = Modifier.fillMaxSize()
            )

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HoldToPeekPill(
                    label = if (pinLocked) "Unlock with PIN to peek" else "Hold to peek",
                    isLocked = pinLocked
                )
                Button(
                    onClick = onPlayVideoUnmasked,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StanRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("viewer_play_video_btn")
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (pinLocked) "Unlock & play video" else "Show & play video",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    } else if (playbackError != null) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "Couldn't play video",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = playbackError.orEmpty(),
                fontSize = 13.sp,
                color = StanTextSecondary
            )
        }
    } else {
        var videoViewRef by remember { mutableStateOf<VideoView?>(null) }

        DisposableEffect(record.id) {
            onDispose {
                try {
                    videoViewRef?.stopPlayback()
                } catch (_: Exception) {
                }
            }
        }

        AndroidView(
            modifier = Modifier
                .fillMaxSize()
                .testTag("viewer_video_player"),
            factory = { ctx ->
                VideoView(ctx).apply {
                    val controller = MediaController(ctx)
                    controller.setAnchorView(this)
                    setMediaController(controller)
                    setOnErrorListener { _, what, extra ->
                        playbackError = "Playback error ($what/$extra)"
                        true
                    }
                    setOnPreparedListener { mp ->
                        mp.isLooping = false
                        start()
                    }
                    try {
                        setVideoURI(Uri.parse(record.mediaStoreUri))
                    } catch (e: Exception) {
                        playbackError = e.localizedMessage ?: "Invalid video URI"
                    }
                    videoViewRef = this
                }
            }
        )
    }
}

@Composable
private fun HoldToPeekPill(
    label: String,
    isLocked: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = StanSurface.copy(alpha = 0.85f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isLocked) Icons.Default.Lock else Icons.Default.Visibility,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White
            )
        }
    }
}

private fun formatViewerSize(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    return if (bytes >= 1024L * 1024L) {
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    } else {
        "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
