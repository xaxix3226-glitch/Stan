package com.example.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AfterSavingCropMode
import com.example.data.CleanedPeriodSummaryRow
import com.example.data.CustomTimeUnit
import com.example.data.HomeWaitingItemsMode
import com.example.data.PermissionDiagnosis
import com.example.data.PopupPreset
import com.example.data.RetentionType
import com.example.data.ScreenshotRecord
import com.example.data.ScreenshotStatus
import com.example.data.StanDatabase
import com.example.data.StanPermissionManager
import com.example.data.StanPreferences
import com.example.detection.StanLogger
import com.example.detection.StanScanRunner
import com.example.service.DailyDigestScheduler
import com.example.service.NotificationActionReceiver
import com.example.service.ScreenshotDeletionScheduler
import com.example.service.ScreenshotMonitorService
import com.example.service.StanNotificationHelper
import com.example.service.StanTileService
import com.example.ui.screens.CleanedPeriod
import com.example.ui.screens.DailyCleanedBarData
import com.example.ui.screens.buildLast7DaysBuckets
import com.example.ui.screens.periodStartTimestamp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar

enum class ScreenshotFilter(val label: String) {
    TO_REVIEW("To review"),
    SCHEDULED("Scheduled"),
    KEPT("Kept"),
    DELETED("Deleted")
}

enum class CaptureListGroup(val title: String, val subtitle: String) {
    SCHEDULED("Scheduled", "Awaiting deletion"),
    EXPIRING_SOON("Expiring Soon", "Next 24 hours"),
    KEPT("Kept", "Saved forever"),
    CLEANED("Cleaned", "Deleted captures"),
    TO_REVIEW("To review", "Waiting for a decision")
}

enum class PauseOption(val label: String) {
    ONE_HOUR("1 Hour"),
    UNTIL_TOMORROW("Until Tomorrow"),
    MANUAL("Until Manually Resumed")
}

data class StanUiState(
    val isSettingsOpen: Boolean = false,
    val isPositionDemoOpen: Boolean = false,
    val isCleanedStatsOpen: Boolean = false,
    val cleanedPeriod: CleanedPeriod = CleanedPeriod.SEVEN_DAYS,
    val activeListGroup: CaptureListGroup? = null,
    val viewingRecordId: Long? = null,
    val isScanning: Boolean = false,
    val toReviewCount: Int = 0,
    val scheduledCount: Int = 0,
    val expiringSoonCount: Int = 0,
    val keptCount: Int = 0,
    val cleanedCount: Int = 0,
    val cleanedTotalBytes: Long = 0L,
    val cleanedThisWeekCount: Int = 0,
    val trackedTotalCount: Int = 0,
    val isMonitoringEnabled: Boolean = true,
    val isPaused: Boolean = false,
    val pauseUntil: Long = 0L,
    val defaultRetentionRule: String = StanPreferences.DEFAULT_RULE_ASK,
    val notificationsEnabled: Boolean = true,
    val dailyDigestEnabled: Boolean = false,
    val dailyDigestHour: Int = StanPreferences.DEFAULT_DAILY_DIGEST_HOUR,
    val dailyDigestMinute: Int = StanPreferences.DEFAULT_DAILY_DIGEST_MINUTE,
    val showDeletionConfirmation: Boolean = true,
    val isOnboardingCompleted: Boolean = false,
    val activeFilter: ScreenshotFilter = ScreenshotFilter.SCHEDULED,
    val bulkSelection: Set<Long> = emptySet(),
    val isBulkMode: Boolean = false,
    val isPrivacyModeEnabled: Boolean = true,
    val popupPresets: List<PopupPreset> = emptyList(),
    val afterSavingCropMode: AfterSavingCropMode = AfterSavingCropMode.KEEP,
    val popupPositionConfig: PopupPositionConfig = PopupPositionConfig.DEFAULT,
    val homeWaitingItemsMode: HomeWaitingItemsMode = HomeWaitingItemsMode.ONLY_WHEN_ITEMS
)

class StanViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val db = StanDatabase.getDatabase(context)
    private val dao = db.screenshotDao()
    private val preferences = StanPreferences(context)

    private var hasUserSelectedFilter = false

    private val _uiState = MutableStateFlow(
        StanUiState(
            isMonitoringEnabled = preferences.isMonitoringEnabled(),
            isPaused = preferences.isPaused(),
            pauseUntil = preferences.getPauseUntil(),
            defaultRetentionRule = preferences.getDefaultRetentionRule(),
            notificationsEnabled = preferences.areNotificationsEnabled(),
            dailyDigestEnabled = preferences.isDailyDigestEnabled(),
            dailyDigestHour = preferences.getDailyDigestHour(),
            dailyDigestMinute = preferences.getDailyDigestMinute(),
            showDeletionConfirmation = preferences.isShowDeletionConfirmation(),
            isOnboardingCompleted = preferences.isOnboardingCompleted(),
            isPrivacyModeEnabled = preferences.isPrivacyModeEnabled(),
            popupPresets = preferences.getPopupPresets(),
            afterSavingCropMode = preferences.getAfterSavingCropMode(),
            popupPositionConfig = preferences.getPopupPositionConfig(),
            homeWaitingItemsMode = preferences.getHomeWaitingItemsMode()
        )
    )
    val uiState: StateFlow<StanUiState> = _uiState.asStateFlow()

    private val _cleanedPeriod = MutableStateFlow(CleanedPeriod.SEVEN_DAYS)

    @OptIn(ExperimentalCoroutinesApi::class)
    val cleanedSummaryFlow: StateFlow<CleanedPeriodSummaryRow> = _cleanedPeriod
        .flatMapLatest { period ->
            dao.getCleanedSummaryFlow(periodStartTimestamp(period))
        }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = CleanedPeriodSummaryRow()
        )

    val weeklyCleanedBarsFlow: StateFlow<List<DailyCleanedBarData>> = dao
        .getDailyCleanedStatsSinceFlow(periodStartTimestamp(CleanedPeriod.SEVEN_DAYS))
        .map { rows -> buildLast7DaysBuckets(rows) }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = buildLast7DaysBuckets(emptyList())
        )

    val allScreenshots = dao.getAllFlow().stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    private val _permissionDiagnosis = MutableStateFlow(StanPermissionManager.diagnose(context))
    val permissionDiagnosis: StateFlow<PermissionDiagnosis> = _permissionDiagnosis.asStateFlow()

    init {
        viewModelScope.launch {
            val startOfWeek = getStartOfWeekTimestamp()
            val group1 = combine(
                dao.getScheduledCountFlow(),
                dao.getKeptCountFlow(),
                dao.getCleanedCountFlow()
            ) { s, k, c -> Triple(s, k, c) }

            val group2 = combine(
                dao.getTotalCleanedBytesFlow(),
                dao.getCleanedThisWeekFlow(startOfWeek),
                dao.getTotalTrackedCountFlow()
            ) { b, w, t -> Triple(b, w, t) }

            data class StatsSnapshot(
                val toReview: Int,
                val scheduled: Int,
                val expiringSoon: Int,
                val kept: Int,
                val cleaned: Int,
                val cleanedBytes: Long,
                val thisWeek: Int,
                val totalTracked: Int,
                val isPaused: Boolean,
                val pauseUntil: Long
            )

            combine(group1, group2, dao.getAllFlow()) { (scheduled, kept, cleaned), (cleanedBytes, thisWeek, totalTracked), all ->
                val now = System.currentTimeMillis()
                val next24h = now + (24L * 60L * 60L * 1000L)
                val toReview = all.count {
                    it.status == ScreenshotStatus.WAITING_FOR_USER ||
                        it.status == ScreenshotStatus.DELETION_FAILED
                }
                val expiringSoon = all.count {
                    it.status == ScreenshotStatus.SCHEDULED &&
                        it.scheduledDeletionAt != null &&
                        it.scheduledDeletionAt <= next24h
                }
                StatsSnapshot(
                    toReview = toReview,
                    scheduled = scheduled,
                    expiringSoon = expiringSoon,
                    kept = kept,
                    cleaned = cleaned,
                    cleanedBytes = cleanedBytes,
                    thisWeek = thisWeek,
                    totalTracked = totalTracked,
                    isPaused = preferences.isPaused(),
                    pauseUntil = preferences.getPauseUntil()
                )
            }
                .flowOn(Dispatchers.Default)
                .collect { snap ->
                    val resolvedFilter = if (hasUserSelectedFilter) {
                        _uiState.value.activeFilter
                    } else if (snap.toReview > 0) {
                        ScreenshotFilter.TO_REVIEW
                    } else {
                        ScreenshotFilter.SCHEDULED
                    }
                    _uiState.value = _uiState.value.copy(
                        toReviewCount = snap.toReview,
                        scheduledCount = snap.scheduled,
                        expiringSoonCount = snap.expiringSoon,
                        keptCount = snap.kept,
                        cleanedCount = snap.cleaned,
                        cleanedTotalBytes = snap.cleanedBytes,
                        cleanedThisWeekCount = snap.thisWeek,
                        trackedTotalCount = snap.totalTracked,
                        activeFilter = resolvedFilter,
                        isPaused = snap.isPaused,
                        pauseUntil = snap.pauseUntil
                    )
                }
        }

        viewModelScope.launch {
            preferences.popupPresetsFlow.collect { presets ->
                _uiState.value = _uiState.value.copy(popupPresets = presets)
            }
        }

        viewModelScope.launch {
            preferences.afterSavingCropModeFlow.collect { mode ->
                _uiState.value = _uiState.value.copy(afterSavingCropMode = mode)
            }
        }

        viewModelScope.launch {
            preferences.popupPositionFlow.collect { config ->
                _uiState.value = _uiState.value.copy(popupPositionConfig = config)
            }
        }

        viewModelScope.launch {
            preferences.homeWaitingItemsModeFlow.collect { mode ->
                _uiState.value = _uiState.value.copy(homeWaitingItemsMode = mode)
            }
        }
    }

    fun setHomeWaitingItemsMode(mode: HomeWaitingItemsMode) {
        preferences.setHomeWaitingItemsMode(mode)
        _uiState.value = _uiState.value.copy(homeWaitingItemsMode = mode)
    }

    fun openSettings() {
        _uiState.value = _uiState.value.copy(
            isSettingsOpen = true,
            isPositionDemoOpen = false,
            isCleanedStatsOpen = false
        )
    }

    fun closeSettings() {
        _uiState.value = _uiState.value.copy(isSettingsOpen = false, isPositionDemoOpen = false)
    }

    fun openPositionDemo() {
        _uiState.value = _uiState.value.copy(isPositionDemoOpen = true)
    }

    fun closePositionDemo() {
        _uiState.value = _uiState.value.copy(isPositionDemoOpen = false)
    }

    fun savePopupPositionConfig(config: PopupPositionConfig) {
        preferences.savePopupPositionConfig(config)
        _uiState.value = _uiState.value.copy(
            popupPositionConfig = config,
            isPositionDemoOpen = false
        )
    }

    fun setPopupPositionPreset(preset: PopupPositionPreset) {
        val current = _uiState.value.popupPositionConfig
        val updated = current.copy(
            preset = preset,
            fractionX = preset.fractionX,
            fractionY = preset.fractionY
        )
        preferences.savePopupPositionConfig(updated)
        _uiState.value = _uiState.value.copy(popupPositionConfig = updated)
    }

    fun setPopupAvoidScreenshotPreview(avoid: Boolean) {
        val current = _uiState.value.popupPositionConfig
        val updated = current.copy(avoidSystemScreenshotPreview = avoid)
        preferences.savePopupPositionConfig(updated)
        _uiState.value = _uiState.value.copy(popupPositionConfig = updated)
    }

    fun openCleanedStats() {
        clearBulkSelection()
        _uiState.value = _uiState.value.copy(
            isCleanedStatsOpen = true,
            isSettingsOpen = false,
            activeListGroup = null,
            viewingRecordId = null
        )
    }

    fun closeCleanedStats() {
        _uiState.value = _uiState.value.copy(isCleanedStatsOpen = false)
    }

    fun setCleanedPeriod(period: CleanedPeriod) {
        _cleanedPeriod.value = period
        _uiState.value = _uiState.value.copy(cleanedPeriod = period)
    }

    fun openListGroup(group: CaptureListGroup) {
        clearBulkSelection()
        _uiState.value = _uiState.value.copy(
            activeListGroup = group,
            isCleanedStatsOpen = false,
            isSettingsOpen = false,
            viewingRecordId = null
        )
    }

    fun closeListGroup() {
        clearBulkSelection()
        _uiState.value = _uiState.value.copy(activeListGroup = null)
    }

    fun openViewer(recordId: Long) {
        _uiState.value = _uiState.value.copy(viewingRecordId = recordId)
    }

    fun closeViewer() {
        _uiState.value = _uiState.value.copy(viewingRecordId = null)
    }

    fun setFilter(filter: ScreenshotFilter) {
        hasUserSelectedFilter = true
        _uiState.value = _uiState.value.copy(activeFilter = filter)
    }

    fun savePopupPreset(slot: Int, amount: Long, unit: CustomTimeUnit, enabled: Boolean = true) {
        preferences.savePopupPreset(slot, amount, unit, enabled)
    }

    fun resetPopupPresets() {
        preferences.resetPopupPresets()
    }

    fun completeOnboarding() {
        preferences.setOnboardingCompleted(true)
        _uiState.value = _uiState.value.copy(isOnboardingCompleted = true)
        if (preferences.isMonitoringEnabled()) {
            ScreenshotMonitorService.start(context)
        }
        catchUpScan()
    }

    /**
     * Cheap incremental scan since the last scan timestamp.
     * Used on automatic triggers (permission grant, onboarding) instead of a full device scan.
     */
    fun catchUpScan() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                StanLogger.i("StanViewModel", "Running incremental catch-up scan")
                val newItems = StanScanRunner.runScan(context, isManualScan = false)
                StanLogger.i("StanViewModel", "Catch-up scan complete: added ${newItems.size} new records")
                if (preferences.isMonitoringEnabled() && !preferences.isPaused()) {
                    ScreenshotDeletionScheduler.executeDeletions(context)
                }
            } catch (e: Exception) {
                StanLogger.e("StanViewModel", "Catch-up scan failed: ${e.message}", e)
            }
        }
    }

    /**
     * Full device scan reserved strictly for the manual "Import existing captures" button in Settings.
     */
    fun scanDeviceNow() {
        viewModelScope.launch(Dispatchers.IO) {
            _uiState.value = _uiState.value.copy(isScanning = true)
            try {
                StanLogger.i("StanViewModel", "User initiated manual scan for screenshots")
                val newItems = StanScanRunner.runScan(context, isManualScan = true)
                StanLogger.i("StanViewModel", "Manual scan complete: added ${newItems.size} new screenshot records")
                ScreenshotDeletionScheduler.executeDeletions(context)
            } catch (e: Exception) {
                StanLogger.e("StanViewModel", "Manual scan failed: ${e.message}", e)
            } finally {
                _uiState.value = _uiState.value.copy(isScanning = false)
            }
        }
    }

    fun setRetention(recordId: Long, retention: RetentionType) {
        viewModelScope.launch(Dispatchers.IO) {
            NotificationActionReceiver.applyRetentionDecision(context, recordId, retention)
            StanNotificationHelper.cancelDecisionNotification(
                context,
                StanNotificationHelper.decisionNotificationId(recordId)
            )
        }
    }

    fun setCustomRetention(recordId: Long, durationMs: Long, customKey: String) {
        viewModelScope.launch(Dispatchers.IO) {
            NotificationActionReceiver.applyRetentionDecision(
                context = context,
                recordId = recordId,
                retention = RetentionType.CUSTOM,
                customDurationMs = durationMs,
                customKey = customKey
            )
            StanNotificationHelper.cancelDecisionNotification(
                context,
                StanNotificationHelper.decisionNotificationId(recordId)
            )
        }
    }

    fun refreshPermissions() {
        _permissionDiagnosis.value = StanPermissionManager.diagnose(context)
    }

    fun deleteNow(record: ScreenshotRecord) {
        viewModelScope.launch(Dispatchers.IO) {
            ScreenshotDeletionScheduler.deleteRecordMedia(context, record, dao, isForeground = true)
            StanNotificationHelper.cancelDecisionNotification(
                context,
                StanNotificationHelper.decisionNotificationId(record.id)
            )
            refreshPermissions()
        }
    }

    fun toggleMonitoring(enabled: Boolean) {
        preferences.setMonitoringEnabled(enabled)
        _uiState.value = _uiState.value.copy(isMonitoringEnabled = enabled)
        if (enabled) {
            preferences.setPauseUntil(0L)
            _uiState.value = _uiState.value.copy(isPaused = false, pauseUntil = 0L)
            ScreenshotMonitorService.start(context)
        } else {
            ScreenshotMonitorService.stop(context)
        }
        StanTileService.requestTileUpdate(context)
    }

    fun pauseMonitoring(option: PauseOption) {
        val now = System.currentTimeMillis()
        val pauseTimestamp = when (option) {
            PauseOption.ONE_HOUR -> now + (60 * 60 * 1000L)
            PauseOption.UNTIL_TOMORROW -> getTomorrowMidnightTimestamp()
            PauseOption.MANUAL -> Long.MAX_VALUE
        }
        preferences.setPauseUntil(pauseTimestamp)
        _uiState.value = _uiState.value.copy(
            isPaused = true,
            pauseUntil = pauseTimestamp
        )
        StanTileService.requestTileUpdate(context)
    }

    fun resumeMonitoring() {
        preferences.setPauseUntil(0L)
        _uiState.value = _uiState.value.copy(
            isPaused = false,
            pauseUntil = 0L
        )
        if (preferences.isMonitoringEnabled()) {
            ScreenshotMonitorService.start(context)
        }
        StanTileService.requestTileUpdate(context)
    }

    fun setDefaultRetentionRule(rule: String) {
        preferences.setDefaultRetentionRule(rule)
        _uiState.value = _uiState.value.copy(defaultRetentionRule = rule)
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        preferences.setNotificationsEnabled(enabled)
        _uiState.value = _uiState.value.copy(notificationsEnabled = enabled)
    }

    fun setDailyDigestEnabled(enabled: Boolean) {
        preferences.setDailyDigestEnabled(enabled)
        _uiState.value = _uiState.value.copy(dailyDigestEnabled = enabled)
        DailyDigestScheduler.onSettingsChanged(context)
    }

    fun setDailyDigestTime(hour: Int, minute: Int) {
        preferences.setDailyDigestTime(hour, minute)
        _uiState.value = _uiState.value.copy(
            dailyDigestHour = hour.coerceIn(0, 23),
            dailyDigestMinute = minute.coerceIn(0, 59)
        )
        DailyDigestScheduler.onSettingsChanged(context)
    }

    fun setShowDeletionConfirmation(show: Boolean) {
        preferences.setShowDeletionConfirmation(show)
        _uiState.value = _uiState.value.copy(showDeletionConfirmation = show)
    }

    fun setPrivacyModeEnabled(enabled: Boolean) {
        preferences.setPrivacyModeEnabled(enabled)
        _uiState.value = _uiState.value.copy(isPrivacyModeEnabled = enabled)
    }

    fun togglePrivacyMode() {
        setPrivacyModeEnabled(!_uiState.value.isPrivacyModeEnabled)
    }

    fun setAfterSavingCropMode(mode: AfterSavingCropMode) {
        preferences.setAfterSavingCropMode(mode)
        _uiState.value = _uiState.value.copy(afterSavingCropMode = mode)
    }

    // Multi-select management
    fun toggleBulkSelection(id: Long) {
        val current = _uiState.value.bulkSelection.toMutableSet()
        if (current.contains(id)) {
            current.remove(id)
        } else {
            current.add(id)
        }
        _uiState.value = _uiState.value.copy(
            bulkSelection = current,
            isBulkMode = current.isNotEmpty()
        )
    }

    fun selectAll(ids: List<Long>) {
        _uiState.value = _uiState.value.copy(
            bulkSelection = ids.toSet(),
            isBulkMode = ids.isNotEmpty()
        )
    }

    fun clearBulkSelection() {
        _uiState.value = _uiState.value.copy(
            bulkSelection = emptySet(),
            isBulkMode = false
        )
    }

    fun bulkKeep() {
        val ids = _uiState.value.bulkSelection.toList()
        viewModelScope.launch(Dispatchers.IO) {
            for (id in ids) {
                NotificationActionReceiver.applyRetentionDecision(context, id, RetentionType.KEEP)
                StanNotificationHelper.cancelDecisionNotification(
                    context,
                    StanNotificationHelper.decisionNotificationId(id)
                )
            }
            clearBulkSelection()
        }
    }

    fun bulkSetRetention(retention: RetentionType) {
        val ids = _uiState.value.bulkSelection.toList()
        viewModelScope.launch(Dispatchers.IO) {
            for (id in ids) {
                NotificationActionReceiver.applyRetentionDecision(context, id, retention)
                StanNotificationHelper.cancelDecisionNotification(
                    context,
                    StanNotificationHelper.decisionNotificationId(id)
                )
            }
            clearBulkSelection()
        }
    }

    fun bulkSetCustomRetention(durationMs: Long, customKey: String) {
        val ids = _uiState.value.bulkSelection.toList()
        viewModelScope.launch(Dispatchers.IO) {
            for (id in ids) {
                NotificationActionReceiver.applyRetentionDecision(
                    context = context,
                    recordId = id,
                    retention = RetentionType.CUSTOM,
                    customDurationMs = durationMs,
                    customKey = customKey
                )
                StanNotificationHelper.cancelDecisionNotification(
                    context,
                    StanNotificationHelper.decisionNotificationId(id)
                )
            }
            clearBulkSelection()
        }
    }

    fun bulkDeleteNow() {
        val ids = _uiState.value.bulkSelection.toList()
        viewModelScope.launch(Dispatchers.IO) {
            val records = ids.mapNotNull { dao.getById(it) }
            val directDeletable = StanPermissionManager.canDeleteDirectly(context)
            if (directDeletable) {
                for (record in records) {
                    ScreenshotDeletionScheduler.deleteRecordMedia(context, record, dao, isForeground = true)
                    StanNotificationHelper.cancelDecisionNotification(
                        context,
                        StanNotificationHelper.decisionNotificationId(record.id)
                    )
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val uris = records.mapNotNull {
                    try { Uri.parse(it.mediaStoreUri) } catch (_: Exception) { null }
                }
                if (records.isNotEmpty() && uris.isNotEmpty()) {
                    uris.chunked(100).forEachIndexed { index, chunkUris ->
                        val start = index * 100
                        val end = minOf(start + 100, records.size)
                        val chunkIds = records.subList(start, end).map { it.id }
                        DeleteRequestActivity.requestDeletion(context, chunkIds, chunkUris)
                    }
                }
            } else {
                for (record in records) {
                    ScreenshotDeletionScheduler.deleteRecordMedia(context, record, dao, isForeground = true)
                }
            }
            refreshPermissions()
            clearBulkSelection()
        }
    }

    private fun getStartOfWeekTimestamp(): Long {
        val calendar = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return calendar.timeInMillis
    }

    private fun getTomorrowMidnightTimestamp(): Long {
        val calendar = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return calendar.timeInMillis
    }
}
