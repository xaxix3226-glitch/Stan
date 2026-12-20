package com.example.ui.components

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import com.example.security.PinLockManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.StanBackground
import com.example.ui.theme.StanTextMuted
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private val videoDurationCache = LruCache<String, Long>(256)

@Composable
fun PrivateThumbnail(
    uriString: String,
    isVideo: Boolean,
    isHidden: Boolean,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    thumbnailSizePx: Int = 192,
    eyeIconSize: Dp = 18.dp,
    showEyeIcon: Boolean = true,
    showVideoBadge: Boolean = true,
    showVideoDuration: Boolean = false,
    scrimAlpha: Float = 0.45f
) {
    val context = LocalContext.current
    val pinState by PinLockManager.stateFlow.collectAsState()
    val pinLocked = pinState.isPinEnabled && !pinState.isUnlocked
    val effectiveHidden = isHidden || pinLocked

    val displayBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        keys = arrayOf<Any>(uriString, isVideo, effectiveHidden, thumbnailSizePx)
    ) {
        value = withContext(Dispatchers.IO) {
            val loaded = loadSmallMediaThumbnail(
                context = context,
                uriString = uriString,
                isVideo = isVideo,
                sizePx = thumbnailSizePx
            ) ?: return@withContext null

            val prepared = ensureSoftwareBitmap(loaded)
            val resultBitmap = if (effectiveHidden) {
                pixelateBitmap(prepared)
            } else {
                prepared
            }
            resultBitmap.asImageBitmap()
        }
    }

    val videoDurationMs by produceState<Long?>(
        initialValue = if (isVideo) videoDurationCache.get(uriString) else null,
        keys = arrayOf<Any>(uriString, isVideo, showVideoDuration)
    ) {
        if (!isVideo || !showVideoDuration || uriString.isBlank()) {
            value = null
            return@produceState
        }
        value = loadVideoDurationMs(context, uriString)
    }

    Box(
        modifier = modifier.background(StanBackground),
        contentAlignment = Alignment.Center
    ) {
        val bmp = displayBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                filterQuality = if (effectiveHidden) FilterQuality.None else FilterQuality.Medium,
                modifier = Modifier.fillMaxSize()
            )
        } else if (!effectiveHidden) {
            Icon(
                imageVector = if (isVideo) Icons.Default.Videocam else Icons.Default.BrokenImage,
                contentDescription = contentDescription,
                tint = StanTextMuted,
                modifier = Modifier.size(eyeIconSize)
            )
        }

        if (effectiveHidden) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha)),
                contentAlignment = Alignment.Center
            ) {
                if (showEyeIcon) {
                    Icon(
                        imageVector = if (pinLocked) Icons.Default.Lock else Icons.Default.VisibilityOff,
                        contentDescription = if (pinLocked) "Locked — enter PIN to view" else "Preview hidden",
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(eyeIconSize)
                    )
                }
            }
        } else if (isVideo && showVideoBadge) {
            Box(
                modifier = Modifier
                    .size((eyeIconSize.value * 1.35f).dp.coerceAtLeast(22.dp))
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.62f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Screen recording",
                    tint = Color.White,
                    modifier = Modifier.size((eyeIconSize.value * 0.9f).dp.coerceAtLeast(14.dp))
                )
            }
        }

        if (isVideo && showVideoBadge && showVideoDuration) {
            val dur = videoDurationMs
            if (dur != null && dur > 0L) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 3.dp, start = 3.dp, end = 3.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(9.dp)
                    )
                    Spacer(modifier = Modifier.width(1.dp))
                    Text(
                        text = formatVideoDuration(dur),
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

internal suspend fun loadVideoDurationMs(
    context: Context,
    uriString: String
): Long? = withContext(Dispatchers.IO) {
    if (uriString.isBlank()) return@withContext null
    videoDurationCache.get(uriString)?.let { return@withContext it }

    val uri = try {
        Uri.parse(uriString)
    } catch (_: Exception) {
        return@withContext null
    }

    var duration: Long? = try {
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.Video.Media.DURATION),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                if (idx != -1 && !cursor.isNull(idx)) cursor.getLong(idx) else null
            } else null
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        null
    }

    if (duration == null || duration <= 0L) {
        val retriever = MediaMetadataRetriever()
        duration = try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
        } catch (_: Throwable) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    if (duration != null && duration > 0L) {
        videoDurationCache.put(uriString, duration)
    }
    duration
}

fun formatVideoDuration(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(1L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

internal fun loadSmallMediaThumbnail(
    context: Context,
    uriString: String,
    isVideo: Boolean,
    sizePx: Int = 192
): Bitmap? {
    if (uriString.isBlank()) return null
    return try {
        val uri = Uri.parse(uriString)
        val resolver = context.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.loadThumbnail(uri, Size(sizePx, sizePx), null)
        } else {
            val id = ContentUris.parseId(uri)
            @Suppress("DEPRECATION")
            if (isVideo) {
                MediaStore.Video.Thumbnails.getThumbnail(
                    resolver,
                    id,
                    MediaStore.Video.Thumbnails.MINI_KIND,
                    null
                )
            } else {
                MediaStore.Images.Thumbnails.getThumbnail(
                    resolver,
                    id,
                    MediaStore.Images.Thumbnails.MINI_KIND,
                    null
                )
            }
        }
    } catch (ce: CancellationException) {
        throw ce
    } catch (_: Throwable) {
        null
    }
}

private fun ensureSoftwareBitmap(bitmap: Bitmap): Bitmap {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
        return bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: bitmap
    }
    return bitmap
}

internal fun pixelateBitmap(source: Bitmap): Bitmap {
    val targetWidth = (source.width / 16).coerceAtLeast(1)
    val targetHeight = (source.height / 16).coerceAtLeast(1)
    return Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true)
}
