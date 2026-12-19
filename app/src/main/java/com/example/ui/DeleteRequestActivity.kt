package com.example.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.detection.StanLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Transparent utility activity to prompt the user with Android's system Scoped Storage
 * confirmation dialog (MediaStore.createDeleteRequest or RecoverableSecurityException IntentSender).
 */
class DeleteRequestActivity : ComponentActivity() {

    companion object {
        const val EXTRA_RECORD_IDS = "extra_record_ids"
        const val EXTRA_URIS = "extra_uris"

        fun requestDeletion(context: Context, recordIds: List<Long>, uris: List<Uri>) {
            if (recordIds.isEmpty() || uris.isEmpty()) return
            try {
                val intent = Intent(context, DeleteRequestActivity::class.java).apply {
                    putExtra(EXTRA_RECORD_IDS, recordIds.toLongArray())
                    putParcelableArrayListExtra(EXTRA_URIS, ArrayList(uris))
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                StanLogger.e("DeleteRequestActivity", "Unable to start DeleteRequestActivity: ${e.message}", e)
            }
        }
    }

    private lateinit var deleteIntentLauncher: ActivityResultLauncher<IntentSenderRequest>
    private var targetRecordIds: LongArray = LongArray(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        targetRecordIds = intent.getLongArrayExtra(EXTRA_RECORD_IDS) ?: LongArray(0)
        val uriList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(EXTRA_URIS, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra(EXTRA_URIS)
        } ?: emptyList<Uri>()

        deleteIntentLauncher = registerForActivityResult(
            ActivityResultContracts.StartIntentSenderForResult()
        ) { result ->
            val granted = result.resultCode == Activity.RESULT_OK
            StanLogger.i("DeleteRequestActivity", "System deletion dialog result: granted=$granted for ${targetRecordIds.size} records")
            CoroutineScope(Dispatchers.IO).launch {
                val db = StanDatabase.getDatabase(applicationContext)
                val dao = db.screenshotDao()
                val now = System.currentTimeMillis()

                for (id in targetRecordIds) {
                    val record = dao.getById(id) ?: continue
                    if (granted) {
                        // System successfully removed media from storage
                        dao.update(
                            record.copy(
                                status = ScreenshotStatus.DELETED,
                                deletedAt = now,
                                failureReason = null,
                                updatedAt = now
                            )
                        )
                    } else {
                        // User cancelled / denied system prompt — keep file untouched and notify user
                        dao.update(
                            record.copy(
                                status = ScreenshotStatus.DELETION_FAILED,
                                failureReason = "System deletion request was denied by user. Tap to retry or grant Media Management.",
                                updatedAt = now
                            )
                        )
                    }
                }
                runOnUiThread {
                    if (!granted && targetRecordIds.isNotEmpty()) {
                        android.widget.Toast.makeText(
                            applicationContext,
                            "Deletion declined — original file was kept.",
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                    finish()
                }
            }
        }

        if (uriList.isNotEmpty()) {
            launchSystemDeleteDialog(uriList)
        } else {
            finish()
        }
    }

    private fun launchSystemDeleteDialog(uris: List<Uri>) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Verify valid content URIs
                val validUris = uris.filter { it.scheme == "content" }
                if (validUris.isEmpty()) {
                    finish()
                    return
                }
                val idsSnapshot = targetRecordIds.copyOf()
                CoroutineScope(Dispatchers.IO).launch {
                    val dao = StanDatabase.getDatabase(applicationContext).screenshotDao()
                    for (i in validUris.indices) {
                        val id = idsSnapshot.getOrNull(i) ?: continue
                        val rec = dao.getById(id) ?: continue
                        if (rec.sizeBytes <= 0L) {
                            val size = queryMediaSizeBytes(validUris[i])
                            if (size > 0L) {
                                dao.update(rec.copy(sizeBytes = size))
                            }
                        }
                    }
                }
                val pi: PendingIntent = MediaStore.createDeleteRequest(contentResolver, validUris)
                val request = IntentSenderRequest.Builder(pi.intentSender).build()
                deleteIntentLauncher.launch(request)
            } else {
                // Pre-Android 11 direct deletion fallback
                CoroutineScope(Dispatchers.IO).launch {
                    val db = StanDatabase.getDatabase(applicationContext)
                    val dao = db.screenshotDao()
                    for (i in uris.indices) {
                        val uri = uris[i]
                        val id = if (i < targetRecordIds.size) targetRecordIds[i] else -1L
                        val record = if (id != -1L) dao.getById(id) else null
                        try {
                            val sizeBeforeDelete = if (record != null && record.sizeBytes <= 0L) queryMediaSizeBytes(uri) else record?.sizeBytes ?: 0L
                            val rows = contentResolver.delete(uri, null, null)
                            if (rows > 0 && record != null) {
                                val now = System.currentTimeMillis()
                                dao.update(
                                    record.copy(
                                        sizeBytes = sizeBeforeDelete.coerceAtLeast(record.sizeBytes),
                                        status = ScreenshotStatus.DELETED,
                                        deletedAt = now,
                                        failureReason = null,
                                        updatedAt = now
                                    )
                                )
                            }
                        } catch (e: Exception) {
                            StanLogger.e("DeleteRequestActivity", "Legacy delete error: ${e.message}")
                            if (record != null) {
                                dao.update(
                                    record.copy(
                                        status = ScreenshotStatus.DELETION_FAILED,
                                        failureReason = "Delete failed: ${e.localizedMessage}",
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                    }
                    runOnUiThread { finish() }
                }
            }
        } catch (e: Exception) {
            StanLogger.e("DeleteRequestActivity", "Failed to create delete request: ${e.message}", e)
            CoroutineScope(Dispatchers.IO).launch {
                val db = StanDatabase.getDatabase(applicationContext)
                val dao = db.screenshotDao()
                val now = System.currentTimeMillis()
                for (id in targetRecordIds) {
                    val record = dao.getById(id) ?: continue
                    dao.update(
                        record.copy(
                            status = ScreenshotStatus.DELETION_FAILED,
                            failureReason = "Android Scoped Storage error: ${e.localizedMessage}. Grant Media Management in Settings.",
                            updatedAt = now
                        )
                    )
                }
                runOnUiThread { finish() }
            }
        }
    }

    private fun queryMediaSizeBytes(uri: Uri): Long {
        return try {
            contentResolver.query(
                uri,
                arrayOf(MediaStore.MediaColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    if (idx != -1 && !cursor.isNull(idx)) cursor.getLong(idx).coerceAtLeast(0L) else 0L
                } else 0L
            } ?: 0L
        } catch (_: Exception) {
            0L
        }
    }
}
