package com.example.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.data.ScreenshotDao
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPermissionManager
import com.example.detection.StanLogger
import com.example.ui.DeleteRequestActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

object ScreenshotDeletionScheduler {

    const val ACTION_EXECUTE_DELETION = "com.example.stan.ACTION_EXECUTE_DELETION"
    const val EXTRA_RECORD_ID = "extra_record_id"
    private const val FAILED_RETRY_BACKOFF_MS = 6 * 60 * 60 * 1000L

    fun scheduleDeletion(context: Context, record: ScreenshotRecord) {
        val deletionTime = record.scheduledDeletionAt ?: return
        if (deletionTime <= System.currentTimeMillis()) {
            // Already expired, execute immediately
            executeDeletions(context, record.id)
            return
        }

        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ScreenshotDeletionReceiver::class.java).apply {
            action = ACTION_EXECUTE_DELETION
            putExtra(EXTRA_RECORD_ID, record.id)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            record.id.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        deletionTime,
                        pendingIntent
                    )
                } else {
                    alarmManager.setWindow(
                        AlarmManager.RTC_WAKEUP,
                        deletionTime,
                        60_000L,
                        pendingIntent
                    )
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(
                    AlarmManager.RTC_WAKEUP,
                    deletionTime,
                    pendingIntent
                )
            } else {
                alarmManager.set(
                    AlarmManager.RTC_WAKEUP,
                    deletionTime,
                    pendingIntent
                )
            }
        } catch (e: Exception) {
            // Fallback to window or standard set
            try {
                alarmManager.set(AlarmManager.RTC_WAKEUP, deletionTime, pendingIntent)
            } catch (ignored: Exception) {
            }
        }
    }

    fun cancelScheduledDeletion(context: Context, recordId: Long) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, ScreenshotDeletionReceiver::class.java).apply {
            action = ACTION_EXECUTE_DELETION
            putExtra(EXTRA_RECORD_ID, recordId)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            recordId.toInt(),
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pendingIntent != null) {
            alarmManager.cancel(pendingIntent)
            pendingIntent.cancel()
        }
    }

    fun executeDeletions(context: Context, targetRecordId: Long? = null, isForeground: Boolean = false) {
        CoroutineScope(Dispatchers.IO).launch {
            val db = StanDatabase.getDatabase(context)
            val dao = db.screenshotDao()
            val now = System.currentTimeMillis()

            val allowedStatuses = setOf(
                ScreenshotStatus.SCHEDULED,
                ScreenshotStatus.WAITING_FOR_USER,
                ScreenshotStatus.DELETION_FAILED
            )
            val recordsToDelete = if (targetRecordId != null) {
                val record = dao.getById(targetRecordId)
                if (record != null &&
                    record.status in allowedStatuses &&
                    record.scheduledDeletionAt != null &&
                    record.scheduledDeletionAt <= now
                ) {
                    listOf(record)
                } else {
                    StanLogger.d(
                        "ScreenshotDeletionScheduler",
                        "Skipping alarm deletion for record $targetRecordId (status=${record?.status}, scheduledDeletionAt=${record?.scheduledDeletionAt}, now=$now)"
                    )
                    emptyList()
                }
            } else {
                dao.getPendingDeletionsWithRetry(now, now - FAILED_RETRY_BACKOFF_MS)
            }

            if (recordsToDelete.isEmpty()) {
                StanLogger.d("ScreenshotDeletionScheduler", "No pending deletions found at timestamp $now")
                return@launch
            }

            StanLogger.i("ScreenshotDeletionScheduler", "Executing deletions for ${recordsToDelete.size} expired screenshot(s)")

            val consentRequiredRecords = mutableListOf<ScreenshotRecord>()

            for (record in recordsToDelete) {
                val deleted = deleteRecordMedia(context, record, dao, isForeground = isForeground)
                if (!deleted && (record.status == ScreenshotStatus.SCHEDULED || record.status == ScreenshotStatus.DELETION_FAILED)) {
                    // Check if updated state indicates confirmation is required
                    val current = dao.getById(record.id)
                    if (current?.status == ScreenshotStatus.DELETION_FAILED &&
                        current.failureReason?.contains("Scoped Storage", ignoreCase = true) == true
                    ) {
                        consentRequiredRecords.add(current)
                    }
                }
            }

            // Handle any items that need Scoped Storage user consent
            if (consentRequiredRecords.isNotEmpty()) {
                StanLogger.w(
                    "ScreenshotDeletionScheduler",
                    "${consentRequiredRecords.size} items require system deletion consent (Media Management not granted)"
                )
                if (isForeground) {
                    val uris = consentRequiredRecords.mapNotNull {
                        try { Uri.parse(it.mediaStoreUri) } catch (e: Exception) { null }
                    }
                    if (uris.isNotEmpty()) {
                        // Chunk into batches of 100 to avoid TransactionTooLargeException
                        uris.chunked(100).forEachIndexed { index, chunkUris ->
                            val chunkIds = consentRequiredRecords.subList(index * 100, minOf((index + 1) * 100, consentRequiredRecords.size)).map { it.id }
                            DeleteRequestActivity.requestDeletion(context, chunkIds, chunkUris)
                        }
                    }
                } else {
                    // Running in background: notify user with action button to confirm deletion
                    StanNotificationHelper.showDeletionConsentNotification(context, consentRequiredRecords)
                }
            }
        }
    }

    suspend fun deleteRecordMedia(
        context: Context,
        record: ScreenshotRecord,
        dao: ScreenshotDao,
        isForeground: Boolean = false
    ): Boolean = withContext(Dispatchers.IO) {
        val uri = try {
            Uri.parse(record.mediaStoreUri)
        } catch (e: Exception) {
            val updated = record.copy(
                status = ScreenshotStatus.DELETION_FAILED,
                failureReason = "Invalid URI format: ${e.message}",
                updatedAt = System.currentTimeMillis()
            )
            dao.update(updated)
            return@withContext false
        }

        // 1. Check if media exists in MediaStore, capture real size if missing, and check file path
        var mediaExistsInStore = false
        var resolvedFilePath: String? = null
        var resolvedSizeBytes = record.sizeBytes.coerceAtLeast(0L)
        try {
            @Suppress("DEPRECATION")
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.SIZE
            )
            context.contentResolver.query(
                uri,
                projection,
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    mediaExistsInStore = true
                    val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (dataCol != -1) {
                        resolvedFilePath = cursor.getString(dataCol)
                    }
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    if (sizeCol != -1 && !cursor.isNull(sizeCol)) {
                        val msSize = cursor.getLong(sizeCol)
                        if (msSize > 0L) {
                            resolvedSizeBytes = msSize
                        }
                    }
                }
            }
        } catch (e: Exception) {
            StanLogger.w("ScreenshotDeletionScheduler", "Query for ${record.displayName} encountered error: ${e.message}")
        }

        // 1. Resolve disk file path (works for screenshots and screen recordings)
        var fileOnDisk = resolvedFilePath?.let { File(it) }
        if (fileOnDisk == null || !fileOnDisk.exists()) {
            if (record.relativePath.isNotBlank()) {
                val rel = File(Environment.getExternalStorageDirectory(), record.relativePath.trim('/') + "/" + record.displayName)
                if (rel.exists()) {
                    fileOnDisk = rel
                }
            }
        }
        if (fileOnDisk == null || !fileOnDisk.exists()) {
            val candidateDirs = listOf(
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screenshots"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Screenshots"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Screen recordings"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Screenshots"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "ScreenCaptures"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "ScreenCapture"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "ScreenRecorder"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Screen recordings"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "ScreenCapture"),
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "Screen recordings")
            )
            for (dir in candidateDirs) {
                val candidate = File(dir, record.displayName)
                if (candidate.exists()) {
                    fileOnDisk = candidate
                    break
                }
            }
        }
        val diskFileExists = fileOnDisk?.exists() == true
        if (resolvedSizeBytes <= 0L && diskFileExists && fileOnDisk != null) {
            val diskLen = fileOnDisk.length()
            if (diskLen > 0L) {
                resolvedSizeBytes = diskLen
            }
        }

        if (!mediaExistsInStore && !diskFileExists) {
            // Screenshot was already removed or moved outside Stan
            StanLogger.i("ScreenshotDeletionScheduler", "Screenshot '${record.displayName}' already removed from storage, marking as MISSING")
            val updated = record.copy(
                status = ScreenshotStatus.MISSING,
                failureReason = "Screenshot was manually deleted or moved prior to expiration",
                updatedAt = System.currentTimeMillis()
            )
            dao.update(updated)
            return@withContext true
        }

        // 2. SILENT PATH A: Direct disk deletion if All Files Access is granted or file is writable
        if (diskFileExists && fileOnDisk != null && (StanPermissionManager.hasAllFilesAccess() || fileOnDisk.canWrite())) {
            try {
                if (fileOnDisk.delete()) {
                    StanLogger.i("ScreenshotDeletionScheduler", "Deleted file from disk directly without prompts: ${fileOnDisk.name}")
                    try {
                        context.contentResolver.delete(uri, null, null)
                    } catch (ignored: Exception) {}

                    val nowDeleted = System.currentTimeMillis()
                    val updated = record.copy(
                        sizeBytes = resolvedSizeBytes,
                        status = ScreenshotStatus.DELETED,
                        deletedAt = nowDeleted,
                        failureReason = null,
                        updatedAt = nowDeleted
                    )
                    dao.update(updated)
                    return@withContext true
                }
            } catch (e: Exception) {
                StanLogger.w("ScreenshotDeletionScheduler", "Direct disk delete threw exception: ${e.message}")
            }
        }

        // 3. SILENT PATH B: MediaStore ContentResolver deletion (silent if MANAGE_MEDIA is granted)
        try {
            val rowsDeleted = context.contentResolver.delete(uri, null, null)
            if (rowsDeleted > 0) {
                StanLogger.i("ScreenshotDeletionScheduler", "Successfully deleted '${record.displayName}' via ContentResolver")
                val nowDeleted = System.currentTimeMillis()
                val updated = record.copy(
                    sizeBytes = resolvedSizeBytes,
                    status = ScreenshotStatus.DELETED,
                    deletedAt = nowDeleted,
                    failureReason = null,
                    updatedAt = nowDeleted
                )
                dao.update(updated)
                return@withContext true
            }
        } catch (securityEx: SecurityException) {
            StanLogger.w("ScreenshotDeletionScheduler", "ContentResolver delete SecurityException for '${record.displayName}': ${securityEx.message}")

            // Only launch the system Scoped Storage dialog if user is actively in foreground requesting deletion
            if (isForeground) {
                try {
                    DeleteRequestActivity.requestDeletion(context, listOf(record.id), listOf(uri))
                    return@withContext true
                } catch (e: Exception) {
                    StanLogger.e("ScreenshotDeletionScheduler", "Failed launching DeleteRequestActivity", e)
                }
            }

            val reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                "Scoped Storage: Grant 'Media Management' in Settings for silent background deletion with zero pop-ups."
            } else {
                "Scoped Storage: Grant 'All Files Access' in Settings to delete without prompts."
            }

            val updated = record.copy(
                status = ScreenshotStatus.DELETION_FAILED,
                failureReason = reason,
                updatedAt = System.currentTimeMillis()
            )
            dao.update(updated)
            return@withContext false
        } catch (e: Exception) {
            StanLogger.e("ScreenshotDeletionScheduler", "Direct ContentResolver delete error", e)
        }

        // 4. Secondary Disk Deletion Attempt if file exists
        if (diskFileExists && fileOnDisk != null) {
            try {
                if (fileOnDisk.delete()) {
                    StanLogger.i("ScreenshotDeletionScheduler", "Deleted file from disk directly: ${fileOnDisk.name}")
                    try {
                        context.contentResolver.delete(uri, null, null)
                    } catch (ignored: Exception) {}

                    val nowDeleted = System.currentTimeMillis()
                    val updated = record.copy(
                        sizeBytes = resolvedSizeBytes,
                        status = ScreenshotStatus.DELETED,
                        deletedAt = nowDeleted,
                        failureReason = null,
                        updatedAt = nowDeleted
                    )
                    dao.update(updated)
                    return@withContext true
                }
            } catch (ignored: Exception) {}
        }

        // 4. If in foreground and not yet prompted, attempt Scoped Storage dialog
        if (isForeground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                DeleteRequestActivity.requestDeletion(context, listOf(record.id), listOf(uri))
                return@withContext true
            } catch (e: Exception) {
                StanLogger.e("ScreenshotDeletionScheduler", "Failed to launch delete request in foreground", e)
            }
        }

        // 5. Final diagnosis if deletion failed
        val diagnosis = StanPermissionManager.diagnose(context)
        val finalReason = when {
            !diagnosis.hasStorageRead -> "Storage permission missing. Enable in Settings."
            !diagnosis.canDeleteSilently -> "Scoped Storage: Tap to confirm deletion or grant Media Management in Settings."
            else -> "MediaStore delete returned 0 rows. File may be locked or read-only."
        }

        val updated = record.copy(
            status = ScreenshotStatus.DELETION_FAILED,
            failureReason = finalReason,
            updatedAt = System.currentTimeMillis()
        )
        dao.update(updated)
        return@withContext false
    }
}
