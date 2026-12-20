package com.example.detection

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.util.Locale

data class DiscoveredScreenshot(
    val uri: Uri,
    val displayName: String,
    val relativePath: String,
    val mimeType: String,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val dateTakenMs: Long,
    val isPending: Boolean = false,
    val dateModifiedSec: Long = 0L,
    val isVideo: Boolean = false
)

data class FileStabilityResult(
    val exists: Boolean,
    val isStable: Boolean,
    val isPending: Boolean,
    val currentSize: Long
)

object ScreenshotDetector {

    // Common screenshot directory keywords across Android OEMs (Samsung, Pixel, Xiaomi, OnePlus, Motorola, etc.)
    val SCREENSHOT_DIR_KEYWORDS = listOf(
        "screenshot",
        "screenshots",
        "screencapture",
        "screencap",
        "screen_shot",
        "screen-shot",
        "captures"
    )

    // Common screenshot filename keywords / prefixes
    val SCREENSHOT_NAME_KEYWORDS = listOf(
        "screenshot",
        "screen_shot",
        "screencap",
        "screencapture",
        "capture_"
    )

    // Common screen recording directory keywords (Movies/Screen records, DCIM/Screen records, etc.)
    val SCREEN_RECORD_DIR_KEYWORDS = listOf(
        "screen record",
        "screen records",
        "screenrecorder",
        "screen_recorder",
        "screen-recording",
        "screen recording",
        "screen_records",
        "screencapture"
    )

    // Common screen recording filename keywords across Android OEMs
    val SCREEN_RECORD_NAME_KEYWORDS = listOf(
        "screen-", // Android AOSP default screen recorder: screen-YYYYMMDD-HHMMSS.mp4
        "screen_recording",
        "screenrecording",
        "screen_record",
        "screenrecord",
        "screenrecorder",
        "screen_recorder",
        "screencast",
        "screen_cast",
        "screen_capture"
    )

    // Non-screenshot camera / download folders and prefixes to guard against false positives
    private val EXCLUDED_DIR_KEYWORDS = listOf(
        "whatsapp",
        "telegram",
        "instagram",
        "twitter",
        "facebook",
        "snapchat"
    )

    // Temporary/intermediate file extensions and patterns to ignore
    private val TEMP_SUFFIXES = listOf(".tmp", ".temp", ".pending", ".part", ".partial", ".crdownload")

    /**
     * Determines whether a given media file is a screenshot based on filename, path, and MIME type.
     */
    fun isScreenshot(
        displayName: String?,
        relativePath: String?,
        mimeType: String?
    ): Boolean {
        val result = evaluateScreenshotCriteria(displayName, relativePath, mimeType)
        return result.isScreenshot
    }

    /**
     * Determines whether a given media file is a screen video recording.
     */
    fun isScreenRecording(
        displayName: String?,
        relativePath: String?,
        mimeType: String?
    ): Boolean {
        val result = evaluateScreenRecordingCriteria(displayName, relativePath, mimeType)
        return result.isScreenRecording
    }

    /**
     * Determines whether a given media file is either a screenshot or screen video recording.
     */
    fun isScreenCapture(
        displayName: String?,
        relativePath: String?,
        mimeType: String?
    ): Boolean {
        return isScreenshot(displayName, relativePath, mimeType) ||
                isScreenRecording(displayName, relativePath, mimeType)
    }

    data class EvaluationResult(
        val isScreenshot: Boolean,
        val reason: String,
        val isVideo: Boolean = false
    )

    data class ScreenRecordingEvaluationResult(
        val isScreenRecording: Boolean,
        val reason: String
    )

    fun evaluateScreenshotCriteria(
        displayName: String?,
        relativePath: String?,
        mimeType: String?
    ): EvaluationResult {
        val name = displayName?.lowercase(Locale.ROOT) ?: ""
        val path = relativePath?.lowercase(Locale.ROOT) ?: ""
        val mime = mimeType?.lowercase(Locale.ROOT) ?: ""

        // Ignore temporary or intermediate hidden files
        if (name.startsWith(".") || name.startsWith("~") || TEMP_SUFFIXES.any { name.endsWith(it) }) {
            return EvaluationResult(false, "Ignored temporary/hidden file ($name)")
        }

        // Must be an image
        val isImg = mime.startsWith("image/") || name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".webp")
        if (!isImg) {
            return EvaluationResult(false, "Not recognized as image mime/ext ($mime, $name)")
        }

        // Check if explicitly inside a known messaging/social folder without "screenshot" in the name
        for (excluded in EXCLUDED_DIR_KEYWORDS) {
            if (path.contains(excluded) && !name.contains("screenshot") && !name.contains("screen_shot")) {
                return EvaluationResult(false, "Excluded social/messaging directory: $path")
            }
        }

        // Camera photo guard: If path is Camera and name is camera standard without "screenshot"
        if ((path.contains("dcim/camera") || path.contains("camera/")) &&
            (name.startsWith("img_") || name.startsWith("pxl_") || name.startsWith("dsc_") || name.startsWith("sam_")) &&
            !name.contains("screenshot") && !name.contains("screen_shot")
        ) {
            return EvaluationResult(false, "Camera standard photo ($name in $path)")
        }

        // Rule 1: Directory contains screenshot keywords (e.g. "Pictures/Screenshots/", "DCIM/Screenshots/", "DCIM/ScreenCapture/")
        val matchedDirKeyword = SCREENSHOT_DIR_KEYWORDS.firstOrNull { path.contains(it) }
        if (matchedDirKeyword != null) {
            return EvaluationResult(true, "Matched directory keyword: '$matchedDirKeyword' in $path")
        }

        // Rule 2: Filename clearly identifies as a screenshot
        val matchedNameKeyword = SCREENSHOT_NAME_KEYWORDS.firstOrNull { name.contains(it) }
        if (matchedNameKeyword != null) {
            return EvaluationResult(true, "Matched filename keyword: '$matchedNameKeyword' in $name")
        }

        return EvaluationResult(false, "Neither folder path ($path) nor filename ($name) matched screenshot criteria")
    }

    fun evaluateScreenRecordingCriteria(
        displayName: String?,
        relativePath: String?,
        mimeType: String?
    ): ScreenRecordingEvaluationResult {
        val name = displayName?.lowercase(Locale.ROOT) ?: ""
        val path = relativePath?.lowercase(Locale.ROOT) ?: ""
        val mime = mimeType?.lowercase(Locale.ROOT) ?: ""

        // Ignore temporary or intermediate hidden files
        if (name.startsWith(".") || name.startsWith("~") || TEMP_SUFFIXES.any { name.endsWith(it) }) {
            return ScreenRecordingEvaluationResult(false, "Ignored temporary/hidden file ($name)")
        }

        // Must be a video
        val isVid = mime.startsWith("video/") || name.endsWith(".mp4") || name.endsWith(".webm") || name.endsWith(".mkv") || name.endsWith(".3gp")
        if (!isVid) {
            return ScreenRecordingEvaluationResult(false, "Not recognized as video mime/ext ($mime, $name)")
        }

        // Check if explicitly inside a known messaging/social folder without "screen" in the name
        for (excluded in EXCLUDED_DIR_KEYWORDS) {
            if (path.contains(excluded) && !name.contains("screen")) {
                return ScreenRecordingEvaluationResult(false, "Excluded social/messaging directory: $path")
            }
        }

        // Camera video guard: If path is Camera and name is camera standard without "screen"
        if ((path.contains("dcim/camera") || path.contains("camera/")) &&
            (name.startsWith("vid_") || name.startsWith("pxl_") || name.startsWith("mov_") || name.startsWith("video_")) &&
            !name.contains("screen")
        ) {
            return ScreenRecordingEvaluationResult(false, "Camera standard video ($name in $path)")
        }

        // Rule 1: Directory contains screen recording keywords
        val matchedDirKeyword = SCREEN_RECORD_DIR_KEYWORDS.firstOrNull { path.contains(it) }
        if (matchedDirKeyword != null) {
            return ScreenRecordingEvaluationResult(true, "Matched directory keyword: '$matchedDirKeyword' in $path")
        }

        // Rule 2: Filename clearly identifies as a screen recording
        val matchedNameKeyword = SCREEN_RECORD_NAME_KEYWORDS.firstOrNull { name.contains(it) }
        if (matchedNameKeyword != null) {
            return ScreenRecordingEvaluationResult(true, "Matched filename keyword: '$matchedNameKeyword' in $name")
        }

        return ScreenRecordingEvaluationResult(false, "Neither folder ($path) nor filename ($name) matched screen recording")
    }

    fun evaluateMediaCriteria(
        displayName: String?,
        relativePath: String?,
        mimeType: String?
    ): EvaluationResult {
        val screenshotResult = evaluateScreenshotCriteria(displayName, relativePath, mimeType)
        if (screenshotResult.isScreenshot) {
            return screenshotResult.copy(isVideo = false)
        }
        val videoResult = evaluateScreenRecordingCriteria(displayName, relativePath, mimeType)
        if (videoResult.isScreenRecording) {
            return EvaluationResult(
                isScreenshot = true,
                reason = videoResult.reason,
                isVideo = true
            )
        }
        return EvaluationResult(
            isScreenshot = false,
            reason = "Neither screenshot nor screen recording criteria matched ($displayName in $relativePath)"
        )
    }

    /**
     * Verifies if a screenshot/video file in MediaStore is stable (not pending and completed writing).
     * When [fastImageCheck] is true (used for screenshots/images), the file is treated as ready
     * as soon as it exists, IS_PENDING = 0, and size > 0 without requiring the size to match twice.
     */
    fun verifyStability(
        context: Context,
        uri: Uri,
        initialSize: Long,
        fastImageCheck: Boolean = false
    ): FileStabilityResult {
        var exists = false
        var isPending = false
        var currentSize = 0L

        val projection = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.SIZE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.MediaColumns.IS_PENDING)
        }

        try {
            context.contentResolver.query(
                uri,
                projection.toTypedArray(),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    exists = true
                    val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    currentSize = c.getLong(sizeCol)

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val pendingCol = c.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                        if (pendingCol != -1) {
                            isPending = c.getInt(pendingCol) == 1
                        }
                    }
                }
            }
        } catch (e: Exception) {
            return FileStabilityResult(exists = false, isStable = false, isPending = false, currentSize = 0L)
        }

        val isStable = if (fastImageCheck) {
            exists && !isPending && currentSize > 0L
        } else {
            exists && !isPending && currentSize > 0L && (initialSize <= 0L || currentSize == initialSize)
        }
        return FileStabilityResult(
            exists = exists,
            isStable = isStable,
            isPending = isPending,
            currentSize = currentSize
        )
    }

    /**
     * Queries a specific MediaStore URI to determine if it is a screenshot or screen recording.
     */
    fun queryScreenshotByUri(context: Context, uri: Uri): DiscoveredScreenshot? {
        val projection = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.MediaColumns.RELATIVE_PATH)
            projection.add(MediaStore.MediaColumns.DATE_TAKEN)
            projection.add(MediaStore.MediaColumns.IS_PENDING)
        } else {
            @Suppress("DEPRECATION")
            projection.add(MediaStore.MediaColumns.DATA)
        }

        try {
            val cursor = context.contentResolver.query(
                uri,
                projection.toTypedArray(),
                null,
                null,
                null
            ) ?: return null

            cursor.use { c ->
                if (c.moveToFirst()) {
                    val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val mimeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                    val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    val dateAddedCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                    val dateModifiedCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)

                    val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    } else {
                        @Suppress("DEPRECATION")
                        c.getColumnIndex(MediaStore.MediaColumns.DATA)
                    }

                    val dateTakenCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                    } else {
                        -1
                    }

                    val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        c.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                    } else {
                        -1
                    }

                    val id = c.getLong(idCol)
                    val displayName = c.getString(nameCol) ?: ""
                    val mimeType = c.getString(mimeCol) ?: "image/png"
                    val size = c.getLong(sizeCol)
                    val dateAdded = c.getLong(dateAddedCol)
                    val dateModified = c.getLong(dateModifiedCol)
                    val relativePath = if (pathCol != -1) c.getString(pathCol) ?: "" else ""
                    val dateTaken = if (dateTakenCol != -1) c.getLong(dateTakenCol) else dateAdded * 1000L
                    val isPending = if (pendingCol != -1) c.getInt(pendingCol) == 1 else false

                    val evaluation = evaluateMediaCriteria(displayName, relativePath, mimeType)
                    if (evaluation.isScreenshot) {
                        val baseContentUri = if (evaluation.isVideo) {
                            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                        } else {
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                        }
                        val contentUri = ContentUris.withAppendedId(baseContentUri, id)
                        return DiscoveredScreenshot(
                            uri = contentUri,
                            displayName = displayName,
                            relativePath = relativePath,
                            mimeType = mimeType,
                            sizeBytes = size,
                            dateAddedSec = dateAdded,
                            dateTakenMs = dateTaken,
                            isPending = isPending,
                            dateModifiedSec = dateModified,
                            isVideo = evaluation.isVideo
                        )
                    } else {
                        StanLogger.d("ScreenshotDetector", "Single item at $uri evaluated as non-screen-capture: ${evaluation.reason}")
                    }
                }
            }
        } catch (e: Exception) {
            StanLogger.e("ScreenshotDetector", "Failed querying single Uri: $uri", e)
        }
        return null
    }

    /**
     * Scans MediaStore for screenshots and screen recordings created or added since minDateAddedSec.
     */
    fun queryRecentScreenshots(
        context: Context,
        minDateAddedSec: Long = 0L,
        limit: Int = 5000
    ): List<DiscoveredScreenshot> {
        val results = mutableListOf<DiscoveredScreenshot>()

        // 1. Scan images (screenshots)
        results.addAll(queryCollection(context, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, isVideo = false, minDateAddedSec, limit))

        // 2. Scan videos (screen recordings)
        results.addAll(queryCollection(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, isVideo = true, minDateAddedSec, limit))

        // Sort combined list by dateAdded descending
        return results.sortedByDescending { it.dateAddedSec }.take(limit)
    }

    private fun queryCollection(
        context: Context,
        collectionUri: Uri,
        isVideo: Boolean,
        minDateAddedSec: Long,
        limit: Int
    ): List<DiscoveredScreenshot> {
        val results = mutableListOf<DiscoveredScreenshot>()
        val projection = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED
        )

        @Suppress("DEPRECATION")
        projection.add(MediaStore.MediaColumns.DATA)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.MediaColumns.RELATIVE_PATH)
            projection.add(MediaStore.MediaColumns.DATE_TAKEN)
            projection.add(MediaStore.MediaColumns.IS_PENDING)
        }

        val selection = if (minDateAddedSec > 0) {
            "${MediaStore.MediaColumns.DATE_ADDED} >= ?"
        } else {
            null
        }
        val selectionArgs = if (minDateAddedSec > 0) {
            arrayOf(minDateAddedSec.toString())
        } else {
            null
        }
        val sortOrder = "${MediaStore.MediaColumns.DATE_ADDED} DESC"

        try {
            val cursor = context.contentResolver.query(
                collectionUri,
                projection.toTypedArray(),
                selection,
                selectionArgs,
                sortOrder
            ) ?: return emptyList()

            cursor.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                val mimeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                val dateAddedCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
                val dateModifiedCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)

                val pathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                } else {
                    @Suppress("DEPRECATION")
                    c.getColumnIndex(MediaStore.MediaColumns.DATA)
                }

                val dateTakenCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                } else {
                    -1
                }

                val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    c.getColumnIndex(MediaStore.MediaColumns.IS_PENDING)
                } else {
                    -1
                }

                var inspected = 0
                while (c.moveToNext()) {
                    inspected++
                    val id = c.getLong(idCol)
                    val displayName = c.getString(nameCol) ?: ""
                    val mimeType = c.getString(mimeCol) ?: if (isVideo) "video/mp4" else "image/png"
                    val size = c.getLong(sizeCol)
                    val dateAdded = c.getLong(dateAddedCol)
                    val dateModified = c.getLong(dateModifiedCol)
                    val relativePath = if (pathCol != -1) c.getString(pathCol) ?: "" else ""
                    val dateTaken = if (dateTakenCol != -1) c.getLong(dateTakenCol) else dateAdded * 1000L
                    val isPending = if (pendingCol != -1) c.getInt(pendingCol) == 1 else false

                    val matches = if (isVideo) {
                        isScreenRecording(displayName, relativePath, mimeType)
                    } else {
                        isScreenshot(displayName, relativePath, mimeType)
                    }

                    if (matches) {
                        val contentUri = ContentUris.withAppendedId(collectionUri, id)
                        results.add(
                            DiscoveredScreenshot(
                                uri = contentUri,
                                displayName = displayName,
                                relativePath = relativePath,
                                mimeType = mimeType,
                                sizeBytes = size,
                                dateAddedSec = dateAdded,
                                dateTakenMs = dateTaken,
                                isPending = isPending,
                                dateModifiedSec = dateModified,
                                isVideo = isVideo
                            )
                        )
                        if (results.size >= limit) {
                            break
                        }
                    }

                    if (minDateAddedSec == 0L && inspected >= 5000) {
                        break
                    }
                }
            }
        } catch (e: Exception) {
            StanLogger.e("ScreenshotDetector", "Failed querying collection $collectionUri", e)
        }
        return results
    }
}
