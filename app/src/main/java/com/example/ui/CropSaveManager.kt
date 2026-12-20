package com.example.ui

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.PopupPreset
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.detection.StanLogger
import com.example.service.ScreenshotDeletionScheduler
import com.example.service.StanNotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Normalized crop rectangle in [0f..1f] relative to the rotated image dimensions.
 */
data class CropRectNorm(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)

    fun isFullImage(epsilon: Float = 0.002f): Boolean {
        return abs(left) <= epsilon &&
            abs(top) <= epsilon &&
            abs(1f - right) <= epsilon &&
            abs(1f - bottom) <= epsilon
    }

    fun clamped(minSize: Float = 0.08f): CropRectNorm {
        val safeMin = minSize.coerceIn(0.02f, 0.5f)
        val l = left.coerceIn(0f, 1f - safeMin)
        val t = top.coerceIn(0f, 1f - safeMin)
        val r = right.coerceIn(l + safeMin, 1f)
        val b = bottom.coerceIn(t + safeMin, 1f)
        return CropRectNorm(l, t, r, b)
    }

    companion object {
        val FULL = CropRectNorm(0f, 0f, 1f, 1f)
    }
}

enum class CropAspectRatio(val label: String, val ratio: Float?) {
    FREE("Free", null),
    SQUARE("1:1", 1f),
    FOUR_THREE("4:3", 4f / 3f),
    SIXTEEN_NINE("16:9", 16f / 9f),
    ORIGINAL("Original", null)
}

data class CropOutputFormat(
    val compressFormat: Bitmap.CompressFormat,
    val mimeType: String,
    val extension: String
)

data class OriginalBackup(
    val id: Long,
    val previousStatus: String,
    val previousRetentionType: String,
    val previousScheduledDeletionAt: Long?,
    val previousFailureReason: String?
)

sealed class CropSaveResult {
    data class Success(
        val newRecord: ScreenshotRecord,
        val originalBackup: OriginalBackup,
        val originalDeleteAtMs: Long
    ) : CropSaveResult()

    data class Failure(val message: String) : CropSaveResult()
}

object CropSaveManager {

    private const val TAG = "CropSaveManager"
    const val UNDO_DELAY_MS = 10_000L

    fun hasImageChanged(cropRect: CropRectNorm, rotationDegrees: Int): Boolean {
        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        return normalizedRotation != 0 || !cropRect.isFullImage()
    }

    /**
     * Fits the largest centered crop rectangle matching [targetAspect] (width/height in pixels)
     * inside the normalized [0..1] image whose pixel aspect ratio is [imageAspect].
     */
    fun fitAspectRect(
        imageAspect: Float,
        targetAspect: Float?,
        currentCenter: Pair<Float, Float> = 0.5f to 0.5f
    ): CropRectNorm {
        if (targetAspect == null || targetAspect <= 0f || imageAspect <= 0f) {
            return CropRectNorm.FULL
        }
        // In normalized coordinates: (w * imageW) / (h * imageH) = targetAspect
        // => w / h = targetAspect / imageAspect
        val normAspect = targetAspect / imageAspect
        val (w, h) = if (normAspect >= 1f) {
            1f to (1f / normAspect).coerceAtMost(1f)
        } else {
            normAspect.coerceAtMost(1f) to 1f
        }
        val halfW = w / 2f
        val halfH = h / 2f
        val cx = currentCenter.first.coerceIn(halfW, 1f - halfW)
        val cy = currentCenter.second.coerceIn(halfH, 1f - halfH)
        return CropRectNorm(
            left = (cx - halfW).coerceIn(0f, 1f),
            top = (cy - halfH).coerceIn(0f, 1f),
            right = (cx + halfW).coerceIn(0f, 1f),
            bottom = (cy + halfH).coerceIn(0f, 1f)
        ).clamped()
    }

    fun resolveOutputFormat(mimeType: String, displayName: String): CropOutputFormat {
        val lowerMime = mimeType.lowercase()
        val lowerName = displayName.lowercase()
        return when {
            lowerMime.contains("jpeg") || lowerMime.contains("jpg") ||
                lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg") -> CropOutputFormat(
                compressFormat = Bitmap.CompressFormat.JPEG,
                mimeType = "image/jpeg",
                extension = "jpg"
            )
            lowerMime.contains("webp") || lowerName.endsWith(".webp") -> {
                @Suppress("DEPRECATION")
                val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSLESS
                } else {
                    Bitmap.CompressFormat.WEBP
                }
                CropOutputFormat(
                    compressFormat = fmt,
                    mimeType = "image/webp",
                    extension = "webp"
                )
            }
            else -> CropOutputFormat(
                compressFormat = Bitmap.CompressFormat.PNG,
                mimeType = "image/png",
                extension = "png"
            )
        }
    }

    fun buildCroppedDisplayName(
        originalName: String,
        extension: String,
        timestampMs: Long = System.currentTimeMillis()
    ): String {
        val base = originalName.substringBeforeLast(".").ifBlank { "Screenshot" }
        val cleanBase = base.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(80)
        return "${cleanBase}_cropped_${timestampMs}.${extension}"
    }

    fun normalizeRelativePath(relativePath: String): String {
        val trimmed = relativePath.trim().trimStart('/')
        return when {
            trimmed.isBlank() -> "${Environment.DIRECTORY_PICTURES}/Screenshots/"
            trimmed.endsWith("/") -> trimmed
            else -> "$trimmed/"
        }
    }

    suspend fun loadBitmapForPreview(
        context: Context,
        uriString: String,
        maxDimensionPx: Int = 1800
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            val uri = Uri.parse(uriString)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val w = info.size.width
                    val h = info.size.height
                    val maxSide = maxOf(w, h)
                    if (maxSide > maxDimensionPx) {
                        val scale = maxDimensionPx.toFloat() / maxSide.toFloat()
                        decoder.setTargetSize(
                            (w * scale).roundToInt().coerceAtLeast(1),
                            (h * scale).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                decodeBitmapLegacyWithExif(context, uri, maxDimensionPx)
            }
        } catch (e: Throwable) {
            StanLogger.e(TAG, "Failed loading preview bitmap: ${e.message}", e)
            null
        }
    }

    private suspend fun loadFullResolutionBitmap(
        context: Context,
        uri: Uri
    ): Bitmap? = withContext(Dispatchers.IO) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    // Safety cap against absurdly huge images OOMing older devices
                    val maxSide = maxOf(info.size.width, info.size.height)
                    if (maxSide > 4096) {
                        val scale = 4096f / maxSide.toFloat()
                        decoder.setTargetSize(
                            (info.size.width * scale).roundToInt().coerceAtLeast(1),
                            (info.size.height * scale).roundToInt().coerceAtLeast(1)
                        )
                    }
                }
            } else {
                decodeBitmapLegacyWithExif(context, uri, maxDimensionPx = 4096)
            }
        } catch (e: Throwable) {
            StanLogger.e(TAG, "Failed decoding full bitmap: ${e.message}", e)
            null
        }
    }

    private fun decodeBitmapLegacyWithExif(
        context: Context,
        uri: Uri,
        maxDimensionPx: Int
    ): Bitmap? {
        val resolver = context.contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val origW = boundsOpts.outWidth
        val origH = boundsOpts.outHeight
        if (origW <= 0 || origH <= 0) return null

        var sampleSize = 1
        while (maxOf(origW / sampleSize, origH / sampleSize) > maxDimensionPx) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val orientation = try {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
        }
        return if (!matrix.isIdentity) {
            Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
        } else {
            raw
        }
    }

    /**
     * Resolves (status, retentionType, scheduledDeletionAt) for a newly saved cropped copy.
     * Ensures ASK_FOR_TIMER never schedules auto-deletion until the user picks a timer.
     */
    fun resolveCroppedCopyRetention(
        nowMs: Long,
        afterSavingMode: com.example.data.AfterSavingCropMode,
        defaultRetentionRule: String,
        targetPreset: PopupPreset?
    ): Triple<String, String, Long?> {
        if (targetPreset != null) {
            val (ret, durationMs, customKey) = targetPreset.resolveRetention()
            return Triple(
                ScreenshotStatus.SCHEDULED,
                customKey ?: ret.name,
                nowMs + durationMs
            )
        }
        return when (afterSavingMode) {
            com.example.data.AfterSavingCropMode.KEEP -> Triple(
                ScreenshotStatus.KEEP,
                RetentionType.KEEP.name,
                null
            )
            com.example.data.AfterSavingCropMode.ASK_FOR_TIMER -> Triple(
                ScreenshotStatus.WAITING_FOR_USER,
                RetentionType.NONE.name,
                null
            )
            com.example.data.AfterSavingCropMode.DEFAULT_TIMER -> {
                val isCustomRule = defaultRetentionRule.startsWith("custom_", ignoreCase = true)
                val customDurationMs = if (isCustomRule) {
                    com.example.data.RetentionHelper.parseCustomDurationMs(defaultRetentionRule)
                } else {
                    null
                }
                val defaultRetention = RetentionType.fromString(defaultRetentionRule)
                when {
                    isCustomRule && customDurationMs != null && customDurationMs > 0L -> Triple(
                        ScreenshotStatus.SCHEDULED,
                        defaultRetentionRule,
                        nowMs + customDurationMs
                    )
                    defaultRetention == RetentionType.KEEP -> Triple(
                        ScreenshotStatus.KEEP,
                        RetentionType.KEEP.name,
                        null
                    )
                    defaultRetention == RetentionType.SKIP -> Triple(
                        ScreenshotStatus.SKIPPED,
                        RetentionType.SKIP.name,
                        null
                    )
                    defaultRetentionRule != com.example.data.StanPreferences.DEFAULT_RULE_ASK &&
                        defaultRetention.durationMs != null &&
                        defaultRetention.durationMs > 0L -> Triple(
                        ScreenshotStatus.SCHEDULED,
                        defaultRetention.name,
                        nowMs + defaultRetention.durationMs
                    )
                    // Default timer is "Ask me" — wait safely without auto-deletion.
                    else -> Triple(
                        ScreenshotStatus.WAITING_FOR_USER,
                        RetentionType.NONE.name,
                        null
                    )
                }
            }
        }
    }

    /**
     * Writes the cropped image as a NEW MediaStore file (same RELATIVE_PATH, IS_PENDING while writing,
     * same format or PNG), inserts its Room record FIRST with createdByStan = true, and ONLY after
     * the write succeeds schedules the original for deletion in 10 seconds so Undo can cancel it.
     */
    suspend fun saveCroppedCopy(
        context: Context,
        original: ScreenshotRecord,
        cropRect: CropRectNorm,
        rotationDegrees: Int,
        targetPreset: PopupPreset?,
        afterSavingMode: com.example.data.AfterSavingCropMode = com.example.data.StanPreferences(context).getAfterSavingCropMode()
    ): CropSaveResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val dao = StanDatabase.getDatabase(context).screenshotDao()
        val prefs = com.example.data.StanPreferences(context)
        var insertedMediaUri: Uri? = null
        var insertedDbId: Long = -1L

        try {
            val origUri = Uri.parse(original.mediaStoreUri)
            val decoded = loadFullResolutionBitmap(context, origUri)
                ?: return@withContext CropSaveResult.Failure("Couldn't read original screenshot.")

            // 1. Apply rotation
            val normRot = ((rotationDegrees % 360) + 360) % 360
            val rotated = if (normRot != 0) {
                val matrix = Matrix().apply { postRotate(normRot.toFloat()) }
                Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            } else {
                decoded
            }

            // 2. Apply crop
            val safeCrop = cropRect.clamped(minSize = 0.02f)
            val x = (safeCrop.left * rotated.width).roundToInt().coerceIn(0, rotated.width - 1)
            val y = (safeCrop.top * rotated.height).roundToInt().coerceIn(0, rotated.height - 1)
            val w = (safeCrop.width * rotated.width).roundToInt().coerceIn(1, rotated.width - x)
            val h = (safeCrop.height * rotated.height).roundToInt().coerceIn(1, rotated.height - y)
            val cropped = Bitmap.createBitmap(rotated, x, y, w, h)

            // 3. Encode into memory first so failures never leave an empty MediaStore row
            val format = resolveOutputFormat(original.mimeType, original.displayName)
            val quality = if (format.compressFormat == Bitmap.CompressFormat.JPEG) 95 else 100
            val encodedBytes = ByteArrayOutputStream().use { baos ->
                val ok = cropped.compress(format.compressFormat, quality, baos)
                if (!ok) {
                    return@withContext CropSaveResult.Failure("Couldn't encode cropped image.")
                }
                baos.toByteArray()
            }
            if (encodedBytes.isEmpty()) {
                return@withContext CropSaveResult.Failure("Cropped image output was empty.")
            }

            // 4. Create pending MediaStore entry in the same RELATIVE_PATH
            val now = System.currentTimeMillis()
            val newDisplayName = buildCroppedDisplayName(original.displayName, format.extension, now)
            val relPath = normalizeRelativePath(original.relativePath)

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, newDisplayName)
                put(MediaStore.Images.Media.MIME_TYPE, format.mimeType)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, relPath)
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                put(MediaStore.Images.Media.DATE_ADDED, now / 1000L)
                put(MediaStore.Images.Media.DATE_MODIFIED, now / 1000L)
            }

            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val newUri = resolver.insert(collection, values)
                ?: return@withContext CropSaveResult.Failure("Couldn't create new file in gallery.")
            insertedMediaUri = newUri

            // 5. Determine target retention for the new cropped copy from setting (or explicit override)
            val (newStatus, newRetentionName, newScheduledAt) = resolveCroppedCopyRetention(
                nowMs = now,
                afterSavingMode = afterSavingMode,
                defaultRetentionRule = prefs.getDefaultRetentionRule(),
                targetPreset = targetPreset
            )

            // 6. IMPORTANT: Insert Room record BEFORE writing & finalizing IS_PENDING=0
            // so MediaStore observers never show a live pop-up or auto-schedule this Stan-created copy.
            val newRecord = ScreenshotRecord(
                mediaStoreUri = newUri.toString(),
                displayName = newDisplayName,
                mimeType = format.mimeType,
                sizeBytes = encodedBytes.size.toLong(),
                relativePath = relPath,
                detectedAt = now,
                scheduledDeletionAt = newScheduledAt,
                retentionType = newRetentionName,
                status = newStatus,
                createdByStan = true,
                isLiveDetection = false,
                createdAt = now,
                updatedAt = now
            )
            insertedDbId = dao.insert(newRecord)
            if (insertedDbId <= 0L) {
                throw IllegalStateException("Failed to insert database record for cropped image.")
            }

            // 7. Write encoded bytes into MediaStore output stream
            val outStream = resolver.openOutputStream(newUri)
                ?: throw IllegalStateException("Couldn't open output stream for new screenshot.")
            outStream.use { stream ->
                stream.write(encodedBytes)
                stream.flush()
            }

            // 8. Clear IS_PENDING so the cropped copy appears in gallery apps
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(newUri, finalizeValues, null, null)
            }

            // Query actual stored size if available
            val actualSize = querySizeBytes(context, newUri) ?: encodedBytes.size.toLong()
            val savedNewRecord = newRecord.copy(id = insertedDbId, sizeBytes = actualSize)
            dao.update(savedNewRecord)

            if (savedNewRecord.status == ScreenshotStatus.SCHEDULED && savedNewRecord.scheduledDeletionAt != null) {
                ScreenshotDeletionScheduler.scheduleDeletion(context, savedNewRecord)
            }

            // Recycle intermediate bitmaps gracefully
            if (cropped !== rotated && cropped !== decoded) cropped.recycle()
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()

            // 9. Back up original state & schedule original deletion in 10 seconds (for Undo)
            val currentOriginal = dao.getById(original.id) ?: original
            val backup = OriginalBackup(
                id = currentOriginal.id,
                previousStatus = currentOriginal.status,
                previousRetentionType = currentOriginal.retentionType,
                previousScheduledDeletionAt = currentOriginal.scheduledDeletionAt,
                previousFailureReason = currentOriginal.failureReason
            )

            val deleteAtMs = now + UNDO_DELAY_MS
            val updatedOriginal = currentOriginal.copy(
                status = ScreenshotStatus.SCHEDULED,
                retentionType = "CROP_REPLACED",
                scheduledDeletionAt = deleteAtMs,
                failureReason = null,
                updatedAt = now
            )
            dao.update(updatedOriginal)
            StanNotificationHelper.cancelDecisionNotification(
                context,
                StanNotificationHelper.decisionNotificationId(currentOriginal.id)
            )
            ScreenshotDeletionScheduler.scheduleDeletion(context, updatedOriginal)

            StanLogger.i(
                TAG,
                "Saved crop '$newDisplayName' (${actualSize}B, status=$newStatus); scheduled original '${original.displayName}' for deletion in 10s"
            )
            CropSaveResult.Success(
                newRecord = savedNewRecord,
                originalBackup = backup,
                originalDeleteAtMs = deleteAtMs
            )
        } catch (e: Throwable) {
            StanLogger.e(TAG, "Crop save failed, rolling back cleanly: ${e.message}", e)
            // Roll back partially written MediaStore row and DB row; original stays untouched.
            insertedMediaUri?.let { uri ->
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Exception) {
                }
            }
            if (insertedDbId > 0L) {
                try {
                    dao.deleteById(insertedDbId)
                } catch (_: Exception) {
                }
            }
            CropSaveResult.Failure(e.localizedMessage ?: "Couldn't save cropped image.")
        }
    }

    suspend fun undoCropOriginalDeletion(
        context: Context,
        backup: OriginalBackup,
        croppedRecord: ScreenshotRecord? = null
    ): Boolean = withContext(Dispatchers.IO) {
        val dao = StanDatabase.getDatabase(context).screenshotDao()
        ScreenshotDeletionScheduler.cancelScheduledDeletion(context, backup.id)

        // Remove the cropped copy (created by Stan, so MediaStore delete succeeds without prompt)
        if (croppedRecord != null) {
            ScreenshotDeletionScheduler.cancelScheduledDeletion(context, croppedRecord.id)
            try {
                context.contentResolver.delete(Uri.parse(croppedRecord.mediaStoreUri), null, null)
            } catch (e: Exception) {
                StanLogger.w(TAG, "Could not delete cropped copy URI during undo: ${e.message}")
            }
            try {
                dao.deleteById(croppedRecord.id)
            } catch (e: Exception) {
                StanLogger.w(TAG, "Could not remove cropped copy DB row during undo: ${e.message}")
            }
        }

        val current = dao.getById(backup.id) ?: return@withContext false
        if (current.status == ScreenshotStatus.DELETED || current.status == ScreenshotStatus.MISSING) {
            return@withContext false
        }
        val restored = current.copy(
            status = backup.previousStatus,
            retentionType = backup.previousRetentionType,
            scheduledDeletionAt = backup.previousScheduledDeletionAt,
            failureReason = backup.previousFailureReason,
            updatedAt = System.currentTimeMillis()
        )
        dao.update(restored)
        if (restored.status == ScreenshotStatus.SCHEDULED &&
            restored.scheduledDeletionAt != null &&
            restored.scheduledDeletionAt > System.currentTimeMillis()
        ) {
            ScreenshotDeletionScheduler.scheduleDeletion(context, restored)
        }
        StanLogger.i(TAG, "Undid crop replacement: restored original ${backup.id} and removed cropped copy ${croppedRecord?.id}")
        true
    }

    suspend fun deleteOriginalAfterUndoWindow(
        context: Context,
        originalId: Long
    ) = withContext(Dispatchers.IO) {
        val dao = StanDatabase.getDatabase(context).screenshotDao()
        val current = dao.getById(originalId) ?: return@withContext
        // Only delete if still marked CROP_REPLACED (user did not press Undo)
        if (current.retentionType != "CROP_REPLACED" ||
            current.status == ScreenshotStatus.DELETED ||
            current.status == ScreenshotStatus.MISSING
        ) {
            return@withContext
        }
        ScreenshotDeletionScheduler.cancelScheduledDeletion(context, originalId)
        ScreenshotDeletionScheduler.deleteRecordMedia(context, current, dao, isForeground = true)
    }

    private fun querySizeBytes(context: Context, uri: Uri): Long? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (idx != -1 && !cursor.isNull(idx)) cursor.getLong(idx) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
