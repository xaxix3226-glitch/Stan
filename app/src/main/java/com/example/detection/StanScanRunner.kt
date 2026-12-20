package com.example.detection

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.example.data.RetentionHelper
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPreferences
import com.example.service.ScreenshotDeletionScheduler
import com.example.service.StanNotificationHelper
import com.example.ui.QuickDecisionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Snapshot of step timings (ms since onChange received) for a single screenshot capture.
 */
data class CaptureLatencySample(
    val uri: String,
    val recordId: Long,
    val displayName: String,
    val onChangeElapsedMs: Long,
    val fileVerifiedMs: Long,
    val dbInsertedMs: Long,
    val overlayShownMs: Long = -1L
)

/**
 * Process-wide coordinator for all MediaStore screenshot/screen-recording scans.
 * Enforces a single process-wide Mutex and processes MediaStore URIs immediately
 * without a fixed delay, coalescing bursts that arrive mid-scan.
 */
object StanScanRunner {

    private const val TAG = "StanScanRunner"
    private const val LATENCY_TAG = "Latency"
    const val DEFAULT_COALESCE_DELAY_MS = 0L
    const val IMAGE_RETRY_DELAY_MS = 70L
    const val IMAGE_MAX_RETRIES = 10
    const val VIDEO_PENDING_RETRY_DELAY_MS = 600L
    const val VIDEO_STABILITY_RETRY_DELAY_MS = 500L
    private const val MAX_TIMING_ENTRIES = 128

    private val scanMutex = Mutex()
    private val pendingUris = ConcurrentLinkedQueue<Uri>()
    private val scanQueued = AtomicBoolean(false)
    private val runnerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val onChangeElapsedByUri = ConcurrentHashMap<String, Long>()
    private val onChangeElapsedByRecordId = ConcurrentHashMap<Long, Long>()
    private val latencySamplesByRecordId = ConcurrentHashMap<Long, CaptureLatencySample>()

    fun recordOnChange(uri: Uri?, timestampMs: Long = SystemClock.elapsedRealtime()): Long {
        if (uri != null) {
            pruneMapIfNeeded(onChangeElapsedByUri)
            onChangeElapsedByUri.putIfAbsent(uri.toString(), timestampMs)
            StanLogger.i(LATENCY_TAG, "onChange received (0ms): uri=$uri")
        } else {
            StanLogger.i(LATENCY_TAG, "onChange received (0ms): uri=null")
        }
        return timestampMs
    }

    fun markOverlayShown(recordId: Long, nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long {
        val startMs = onChangeElapsedByRecordId.remove(recordId) ?: return -1L
        val elapsed = (nowElapsedMs - startMs).coerceAtLeast(0L)
        val prev = latencySamplesByRecordId[recordId]
        if (prev != null) {
            latencySamplesByRecordId[recordId] = prev.copy(overlayShownMs = elapsed)
        }
        StanLogger.i(LATENCY_TAG, "overlay shown (+${elapsed}ms): recordId=$recordId")
        return elapsed
    }

    fun getLastLatencySample(recordId: Long): CaptureLatencySample? = latencySamplesByRecordId[recordId]

    fun clearLatencyTrackingForTests() {
        onChangeElapsedByUri.clear()
        onChangeElapsedByRecordId.clear()
        latencySamplesByRecordId.clear()
    }

    private fun <K, V> pruneMapIfNeeded(map: ConcurrentHashMap<K, V>) {
        if (map.size > MAX_TIMING_ENTRIES) {
            val iterator = map.entries.iterator()
            var removed = 0
            while (iterator.hasNext() && removed < MAX_TIMING_ENTRIES / 2) {
                iterator.next()
                iterator.remove()
                removed++
            }
        }
    }

    fun onMediaStoreChanged(context: Context, uri: Uri?) {
        recordOnChange(uri)
        if (uri != null) {
            pendingUris.add(uri)
        }
        enqueueCoalescedScan(context, delayMs = DEFAULT_COALESCE_DELAY_MS)
    }

    fun enqueueCoalescedScan(context: Context, delayMs: Long = DEFAULT_COALESCE_DELAY_MS) {
        val appContext = context.applicationContext
        if (scanQueued.compareAndSet(false, true)) {
            runnerScope.launch {
                try {
                    if (delayMs > 0L) {
                        delay(delayMs)
                    }
                    drainAndScan(appContext)
                } catch (e: Exception) {
                    scanQueued.set(false)
                    StanLogger.e(TAG, "Coalesced scan failed: ${e.message}", e)
                }
            }
        }
    }

    fun triggerAsyncScan(context: Context, targetUris: List<Uri> = emptyList()) {
        val appContext = context.applicationContext
        runnerScope.launch {
            try {
                val found = runScan(
                    context = appContext,
                    isManualScan = false,
                    targetUris = targetUris
                )
                StanLogger.i(TAG, "Async scan completed, found ${found.size} new captures")
                val prefs = StanPreferences(appContext)
                if (prefs.isMonitoringEnabled() && !prefs.isPaused()) {
                    ScreenshotDeletionScheduler.executeDeletions(appContext)
                }
            } catch (e: Exception) {
                StanLogger.e(TAG, "Async scan failed: ${e.message}", e)
            }
        }
    }

    private suspend fun drainAndScan(appContext: Context) {
        scanMutex.withLock {
            // Reset flag BEFORE draining so any concurrent onChange either gets included
            // in this drain or reliably sees false and schedules a follow-up scan.
            scanQueued.set(false)
            val batchUris = drainPendingUris()
            val found = processNewScreenshotsInternal(
                context = appContext,
                isManualScan = false,
                targetUris = batchUris
            )
            StanLogger.i(TAG, "Immediate scan completed, found ${found.size} new captures")
            val prefs = StanPreferences(appContext)
            if (prefs.isMonitoringEnabled() && !prefs.isPaused()) {
                ScreenshotDeletionScheduler.executeDeletions(appContext)
            }
        }
    }

    suspend fun runScan(
        context: Context,
        isManualScan: Boolean = false,
        targetUris: List<Uri> = emptyList()
    ): List<ScreenshotRecord> {
        val appContext = context.applicationContext
        return scanMutex.withLock {
            val drained = drainPendingUris()
            val mergedUris = if (drained.isEmpty()) {
                targetUris
            } else {
                (targetUris + drained).distinct()
            }
            processNewScreenshotsInternal(
                context = appContext,
                isManualScan = isManualScan,
                targetUris = mergedUris
            )
        }
    }

    private fun drainPendingUris(): List<Uri> {
        val batch = mutableListOf<Uri>()
        while (true) {
            val uri = pendingUris.poll() ?: break
            batch.add(uri)
        }
        return batch.distinct()
    }

    private suspend fun processNewScreenshotsInternal(
        context: Context,
        isManualScan: Boolean,
        targetUris: List<Uri>
    ): List<ScreenshotRecord> {
        val preferences = StanPreferences(context)
        if (!preferences.isMonitoringEnabled() && !isManualScan) {
            StanLogger.i(TAG, "Scan skipped: monitoring is disabled")
            return emptyList()
        }
        if (preferences.isPaused() && !isManualScan) {
            StanLogger.i(TAG, "Scan skipped: monitoring is currently paused")
            return emptyList()
        }

        val db = StanDatabase.getDatabase(context)
        val dao = db.screenshotDao()

        val candidates = mutableMapOf<String, DiscoveredScreenshot>()
        val resolvedTargetUriSet = mutableSetOf<Uri>()
        val targetStartTimes = mutableMapOf<String, Long>()

        // 1. Direct evaluation of specific URIs from ContentObserver / JobScheduler triggers
        for (targetUri in targetUris) {
            val uriKey = targetUri.toString()
            val startMs = onChangeElapsedByUri[uriKey] ?: SystemClock.elapsedRealtime()
            var single = ScreenshotDetector.queryScreenshotByUri(context, targetUri)
            // If MediaStore row is momentarily unavailable right after onChange, do short retries
            var lookupAttempt = 0
            while (single == null && lookupAttempt < 3) {
                delay(IMAGE_RETRY_DELAY_MS)
                single = ScreenshotDetector.queryScreenshotByUri(context, targetUri)
                lookupAttempt++
            }
            if (single != null) {
                val singleKey = single.uri.toString()
                candidates[singleKey] = single
                resolvedTargetUriSet.add(single.uri)
                targetStartTimes[singleKey] = startMs
                onChangeElapsedByUri.putIfAbsent(singleKey, startMs)
            }
        }

        // 2. Skip full gallery scan whenever specific URI(s) were supplied by onChange (non-manual).
        val lastScanSec = preferences.getLastScanTimestamp() / 1000L
        val shouldRunGalleryScan = isManualScan || targetUris.isEmpty()

        if (shouldRunGalleryScan) {
            val minTimeSec = if (isManualScan) {
                0L
            } else if (lastScanSec > 0) {
                (lastScanSec - 120L).coerceAtLeast(0L)
            } else {
                (System.currentTimeMillis() / 1000L) - 300L
            }

            StanLogger.d(TAG, "Starting gallery scan with minDateAddedSec=$minTimeSec, isManualScan=$isManualScan")

            val discovered = ScreenshotDetector.queryRecentScreenshots(
                context = context,
                minDateAddedSec = minTimeSec,
                limit = if (isManualScan) 5000 else 1000
            )

            for (item in discovered) {
                candidates[item.uri.toString()] = item
            }
        } else {
            StanLogger.d(TAG, "URI-only fast path: skipping full gallery scan for ${targetUris.size} URI(s)")
        }

        StanLogger.d(TAG, "Discovered ${candidates.size} candidates from MediaStore")

        val newRecords = mutableListOf<ScreenshotRecord>()
        val defaultRule = preferences.getDefaultRetentionRule()
        val defaultRetention = RetentionType.fromString(defaultRule)

        for (item in candidates.values) {
            val uriStr = item.uri.toString()
            val startElapsedMs = targetStartTimes[uriStr]
                ?: onChangeElapsedByUri[uriStr]
                ?: SystemClock.elapsedRealtime()

            // Duplicate prevention FIRST (cheap indexed room query) so already-tracked URIs
            // never pay verification/retry cost or re-trigger popups.
            val existingByUri = dao.getByUri(uriStr)
            if (existingByUri != null) {
                onChangeElapsedByUri.remove(uriStr)
                if (existingByUri.createdByStan) {
                    StanLogger.d(TAG, "Ignoring Stan-created file: ${item.displayName}")
                } else {
                    StanLogger.d(TAG, "Candidate already tracked by URI: ${item.displayName}")
                }
                continue
            }

            // Fast stability check for screenshots (IS_PENDING == 0 && size > 0, no double-size match).
            // Videos keep the existing full recording-completion check.
            val fastImage = !item.isVideo
            var stability = ScreenshotDetector.verifyStability(
                context = context,
                uri = item.uri,
                initialSize = item.sizeBytes,
                fastImageCheck = fastImage
            )
            if (!stability.exists) {
                onChangeElapsedByUri.remove(uriStr)
                StanLogger.w(TAG, "Candidate discarded: file does not exist in MediaStore (${item.displayName})")
                continue
            }

            if (item.isVideo && stability.isPending) {
                // Screen recording special handling: if actively pending, wait until recording finishes.
                var pendingRetries = 0
                while (stability.isPending && pendingRetries < 3) {
                    delay(VIDEO_PENDING_RETRY_DELAY_MS)
                    stability = ScreenshotDetector.verifyStability(context, item.uri, stability.currentSize, fastImageCheck = false)
                    pendingRetries++
                }
                if (stability.isPending) {
                    onChangeElapsedByUri.remove(uriStr)
                    StanLogger.i(TAG, "Screen recording is currently in progress: ${item.displayName}. Waiting until user presses stop.")
                    continue
                }
            }

            // Wait for file writing completion and container finalization
            var attempts = 0
            val maxAttempts = if (item.isVideo) 6 else IMAGE_MAX_RETRIES
            val retryDelayMs = if (item.isVideo) VIDEO_STABILITY_RETRY_DELAY_MS else IMAGE_RETRY_DELAY_MS
            while (!stability.isStable && attempts < maxAttempts) {
                StanLogger.d(TAG, "Candidate writing/pending, waiting ${retryDelayMs}ms (attempt ${attempts + 1}): ${item.displayName}")
                delay(retryDelayMs)
                stability = ScreenshotDetector.verifyStability(
                    context = context,
                    uri = item.uri,
                    initialSize = stability.currentSize,
                    fastImageCheck = fastImage
                )
                attempts++
            }
            if (!stability.exists || stability.isPending) {
                onChangeElapsedByUri.remove(uriStr)
                StanLogger.w(TAG, "Candidate vanished or still pending: ${item.displayName}")
                continue
            }

            val finalSizeBytes = stability.currentSize.coerceAtLeast(item.sizeBytes)
            if (finalSizeBytes <= 0L) {
                onChangeElapsedByUri.remove(uriStr)
                StanLogger.w(TAG, "Candidate has 0 byte size: ${item.displayName}")
                continue
            }

            val verifiedElapsedMs = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(0L)
            StanLogger.i(LATENCY_TAG, "file verified (+${verifiedElapsedMs}ms, attempts=$attempts): ${item.displayName}")

            val existingByName = dao.getByDisplayName(item.displayName)
            if (existingByName != null && existingByName.sizeBytes == finalSizeBytes) {
                onChangeElapsedByUri.remove(uriStr)
                StanLogger.d(TAG, "Candidate already tracked by name & matching size: ${item.displayName}")
                continue
            }

            val now = System.currentTimeMillis()
            val nowSec = now / 1000L
            val isLiveDetection = !isManualScan && (
                item.uri in resolvedTargetUriSet ||
                (lastScanSec > 0L && maxOf(item.dateAddedSec, item.dateModifiedSec) >= nowSec - 90L)
            )

            val isCustomRule = defaultRule.startsWith("custom_", ignoreCase = true)
            val customDurationMs = if (isCustomRule) RetentionHelper.parseCustomDurationMs(defaultRule) else null

            val initialStatus: String
            val initialRetentionName: String
            val scheduledDeletionAt: Long?

            if (!isLiveDetection) {
                // Imported ("Scan device") or catch-up items must never be auto-deleted and must never pop up.
                when (defaultRetention) {
                    RetentionType.KEEP -> {
                        initialStatus = ScreenshotStatus.KEEP
                        initialRetentionName = RetentionType.KEEP.name
                    }
                    RetentionType.SKIP -> {
                        initialStatus = ScreenshotStatus.SKIPPED
                        initialRetentionName = RetentionType.SKIP.name
                    }
                    else -> {
                        initialStatus = ScreenshotStatus.WAITING_FOR_USER
                        initialRetentionName = RetentionType.NONE.name
                    }
                }
                scheduledDeletionAt = null
            } else if (isCustomRule && customDurationMs != null && customDurationMs > 0L) {
                initialStatus = ScreenshotStatus.SCHEDULED
                initialRetentionName = defaultRule
                scheduledDeletionAt = now + customDurationMs
            } else if (defaultRetention == RetentionType.KEEP) {
                initialStatus = ScreenshotStatus.KEEP
                initialRetentionName = RetentionType.KEEP.name
                scheduledDeletionAt = null
            } else if (defaultRetention == RetentionType.SKIP) {
                initialStatus = ScreenshotStatus.SKIPPED
                initialRetentionName = RetentionType.SKIP.name
                scheduledDeletionAt = null
            } else if (defaultRule != StanPreferences.DEFAULT_RULE_ASK &&
                defaultRetention.durationMs != null &&
                defaultRetention.durationMs > 0L
            ) {
                initialStatus = ScreenshotStatus.SCHEDULED
                initialRetentionName = defaultRetention.name
                scheduledDeletionAt = now + defaultRetention.durationMs
            } else {
                // Live detection awaiting user choice gets the 24-hour fallback timer.
                initialStatus = ScreenshotStatus.WAITING_FOR_USER
                initialRetentionName = RetentionType.NONE.name
                scheduledDeletionAt = now + (24 * 60 * 60 * 1000L)
            }

            val record = ScreenshotRecord(
                mediaStoreUri = uriStr,
                displayName = item.displayName,
                mimeType = item.mimeType,
                sizeBytes = finalSizeBytes,
                relativePath = item.relativePath,
                detectedAt = now,
                scheduledDeletionAt = scheduledDeletionAt,
                retentionType = initialRetentionName,
                status = initialStatus,
                isLiveDetection = isLiveDetection,
                createdAt = now,
                updatedAt = now
            )

            val newId = dao.insert(record)
            if (newId > 0) {
                val insertedRecord = record.copy(id = newId)
                val dbInsertedElapsedMs = (SystemClock.elapsedRealtime() - startElapsedMs).coerceAtLeast(0L)
                onChangeElapsedByUri.remove(uriStr)
                pruneMapIfNeeded(onChangeElapsedByRecordId)
                pruneMapIfNeeded(latencySamplesByRecordId)
                onChangeElapsedByRecordId[insertedRecord.id] = startElapsedMs
                latencySamplesByRecordId[insertedRecord.id] = CaptureLatencySample(
                    uri = uriStr,
                    recordId = insertedRecord.id,
                    displayName = insertedRecord.displayName,
                    onChangeElapsedMs = startElapsedMs,
                    fileVerifiedMs = verifiedElapsedMs,
                    dbInsertedMs = dbInsertedElapsedMs
                )
                StanLogger.i(LATENCY_TAG, "DB record inserted (+${dbInsertedElapsedMs}ms): recordId=${insertedRecord.id} '${insertedRecord.displayName}'")

                // Show overlay back-to-back with DB insert BEFORE alarm scheduling or notification posting
                if (isLiveDetection && initialStatus == ScreenshotStatus.WAITING_FOR_USER) {
                    com.example.ui.QuickDecisionOverlayManager.primeRecord(insertedRecord)
                    QuickDecisionManager.showDecisionPopup(context, insertedRecord.id)
                }

                preferences.setLastCapture(now, insertedRecord.displayName)
                StanLogger.i(TAG, "Tracked capture '${insertedRecord.displayName}' (live=$isLiveDetection, status=$initialStatus, rule=$initialRetentionName)")

                if (scheduledDeletionAt != null &&
                    (initialStatus == ScreenshotStatus.SCHEDULED || initialStatus == ScreenshotStatus.WAITING_FOR_USER)
                ) {
                    ScreenshotDeletionScheduler.scheduleDeletion(context, insertedRecord)
                }

                if (isLiveDetection && initialStatus == ScreenshotStatus.WAITING_FOR_USER &&
                    preferences.areNotificationsEnabled()
                ) {
                    StanNotificationHelper.showScreenshotDetectedNotification(context, insertedRecord)
                }

                newRecords.add(insertedRecord)
            } else {
                onChangeElapsedByUri.remove(uriStr)
                StanLogger.e(TAG, "Failed to insert database record for ${item.displayName}")
            }
        }

        preferences.setLastScanTimestamp(System.currentTimeMillis())
        return newRecords
    }
}
