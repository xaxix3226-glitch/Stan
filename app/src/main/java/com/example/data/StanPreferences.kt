package com.example.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class StanPreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("stan_preferences", Context.MODE_PRIVATE)

    companion object {
        const val KEY_MONITORING_ENABLED = "key_monitoring_enabled"
        const val KEY_DEFAULT_RETENTION = "key_default_retention"
        const val KEY_NOTIFICATIONS_ENABLED = "key_notifications_enabled"
        const val KEY_SHOW_DELETION_CONFIRMATION = "key_show_deletion_confirmation"
        const val KEY_PAUSE_UNTIL = "key_pause_until"
        const val KEY_ONBOARDING_COMPLETED = "key_onboarding_completed"
        const val KEY_LAST_SCAN = "key_last_scan"
        const val KEY_LAST_CAPTURE_AT = "key_last_capture_at"
        const val KEY_LAST_CAPTURE_NAME = "key_last_capture_name"
        const val KEY_PRIVACY_MODE = "key_privacy_mode"
        const val KEY_PENDING_EDIT_RECORD_ID = "key_pending_edit_record_id"
        const val KEY_DAILY_DIGEST_ENABLED = "key_daily_digest_enabled"
        const val KEY_DAILY_DIGEST_HOUR = "key_daily_digest_hour"
        const val KEY_DAILY_DIGEST_MINUTE = "key_daily_digest_minute"
        const val KEY_DAILY_DIGEST_LAST_DAY = "key_daily_digest_last_day"

        const val DEFAULT_DAILY_DIGEST_HOUR = 9
        const val DEFAULT_DAILY_DIGEST_MINUTE = 0

        const val DEFAULT_RULE_ASK = "ASK_EVERY_TIME"
        const val DEFAULT_RULE_KEEP = "KEEP"
        const val DEFAULT_RULE_10_MIN = "TEN_MIN"
        const val DEFAULT_RULE_1_HOUR = "ONE_HOUR"
        const val DEFAULT_RULE_3_DAYS = "THREE_DAYS"
        const val DEFAULT_RULE_14_DAYS = "FOURTEEN_DAYS"
        const val DEFAULT_RULE_30_DAYS = "THIRTY_DAYS"

        const val KEY_PRESET_1 = "key_preset_1"
        const val KEY_PRESET_2 = "key_preset_2"
        const val KEY_PRESET_3 = "key_preset_3"
        const val KEY_PRESET_4 = "key_preset_4"
        const val KEY_PRESET_5 = "key_preset_5"
        const val KEY_PRESET_6 = "key_preset_6"
        const val KEY_PRESET_7 = "key_preset_7"
        const val KEY_PRESET_8 = "key_preset_8"
    }

    private val _monitoringEnabledFlow = MutableStateFlow(isMonitoringEnabled())
    val monitoringEnabledFlow: StateFlow<Boolean> = _monitoringEnabledFlow.asStateFlow()

    private val _pauseUntilFlow = MutableStateFlow(getPauseUntil())
    val pauseUntilFlow: StateFlow<Long> = _pauseUntilFlow.asStateFlow()

    private val _defaultRetentionFlow = MutableStateFlow(getDefaultRetentionRule())
    val defaultRetentionFlow: StateFlow<String> = _defaultRetentionFlow.asStateFlow()

    private val _popupPresetsFlow = MutableStateFlow(getPopupPresets())
    val popupPresetsFlow: StateFlow<List<PopupPreset>> = _popupPresetsFlow.asStateFlow()

    private val _privacyModeFlow = MutableStateFlow(isPrivacyModeEnabled())
    val privacyModeFlow: StateFlow<Boolean> = _privacyModeFlow.asStateFlow()

    fun getPopupPresets(): List<PopupPreset> {
        return listOf(
            // Main slots (1-4)
            PopupPreset.deserialize(1, prefs.getString(KEY_PRESET_1, null), 10, CustomTimeUnit.MINUTES, true),
            PopupPreset.deserialize(2, prefs.getString(KEY_PRESET_2, null), 1, CustomTimeUnit.HOURS, true),
            PopupPreset.deserialize(3, prefs.getString(KEY_PRESET_3, null), 3, CustomTimeUnit.DAYS, true),
            PopupPreset.deserialize(4, prefs.getString(KEY_PRESET_4, null), 14, CustomTimeUnit.DAYS, true),
            // Extra slots (5-8)
            PopupPreset.deserialize(5, prefs.getString(KEY_PRESET_5, null), 30, CustomTimeUnit.MINUTES, true),
            PopupPreset.deserialize(6, prefs.getString(KEY_PRESET_6, null), 6, CustomTimeUnit.HOURS, true),
            PopupPreset.deserialize(7, prefs.getString(KEY_PRESET_7, null), 7, CustomTimeUnit.DAYS, true),
            PopupPreset.deserialize(8, prefs.getString(KEY_PRESET_8, null), 30, CustomTimeUnit.DAYS, true)
        )
    }

    fun getMainPresets(): List<PopupPreset> = getPopupPresets().filter { it.isMainSlot }

    fun getExtraPresets(): List<PopupPreset> = getPopupPresets().filter { it.isExtraSlot }

    fun getEnabledExtraPresets(): List<PopupPreset> = getExtraPresets().filter { it.enabled }

    fun savePopupPreset(slot: Int, amount: Long, unit: CustomTimeUnit, enabled: Boolean = true) {
        val key = when (slot) {
            1 -> KEY_PRESET_1
            2 -> KEY_PRESET_2
            3 -> KEY_PRESET_3
            4 -> KEY_PRESET_4
            5 -> KEY_PRESET_5
            6 -> KEY_PRESET_6
            7 -> KEY_PRESET_7
            8 -> KEY_PRESET_8
            else -> return
        }
        val effectiveEnabled = if (slot in 1..4) true else enabled
        val safeAmount = amount.coerceAtLeast(1L)
        prefs.edit().putString(key, PopupPreset(slot, safeAmount, unit, effectiveEnabled).serialize()).apply()
        _popupPresetsFlow.value = getPopupPresets()
    }

    fun resetPopupPresets() {
        prefs.edit()
            .remove(KEY_PRESET_1)
            .remove(KEY_PRESET_2)
            .remove(KEY_PRESET_3)
            .remove(KEY_PRESET_4)
            .remove(KEY_PRESET_5)
            .remove(KEY_PRESET_6)
            .remove(KEY_PRESET_7)
            .remove(KEY_PRESET_8)
            .apply()
        _popupPresetsFlow.value = getPopupPresets()
    }

    fun isMonitoringEnabled(): Boolean = prefs.getBoolean(KEY_MONITORING_ENABLED, true)

    fun setMonitoringEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MONITORING_ENABLED, enabled).apply()
        _monitoringEnabledFlow.value = enabled
    }

    fun getDefaultRetentionRule(): String = prefs.getString(KEY_DEFAULT_RETENTION, DEFAULT_RULE_ASK) ?: DEFAULT_RULE_ASK

    fun setDefaultRetentionRule(rule: String) {
        prefs.edit().putString(KEY_DEFAULT_RETENTION, rule).apply()
        _defaultRetentionFlow.value = rule
    }

    fun areNotificationsEnabled(): Boolean = prefs.getBoolean(KEY_NOTIFICATIONS_ENABLED, true)

    fun setNotificationsEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFICATIONS_ENABLED, enabled).apply()
    }

    fun isShowDeletionConfirmation(): Boolean = prefs.getBoolean(KEY_SHOW_DELETION_CONFIRMATION, false)

    fun setShowDeletionConfirmation(show: Boolean) {
        prefs.edit().putBoolean(KEY_SHOW_DELETION_CONFIRMATION, show).apply()
    }

    fun getPauseUntil(): Long = prefs.getLong(KEY_PAUSE_UNTIL, 0L)

    fun setPauseUntil(timestamp: Long) {
        prefs.edit().putLong(KEY_PAUSE_UNTIL, timestamp).apply()
        _pauseUntilFlow.value = timestamp
    }

    fun isPaused(): Boolean {
        val pauseUntil = getPauseUntil()
        return pauseUntil > System.currentTimeMillis()
    }

    fun isOnboardingCompleted(): Boolean = prefs.getBoolean(KEY_ONBOARDING_COMPLETED, false)

    fun setOnboardingCompleted(completed: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_COMPLETED, completed).apply()
    }

    fun getLastScanTimestamp(): Long = prefs.getLong(KEY_LAST_SCAN, 0L)

    fun setLastScanTimestamp(timestamp: Long) {
        prefs.edit().putLong(KEY_LAST_SCAN, timestamp).apply()
    }

    fun getLastCaptureTimestamp(): Long = prefs.getLong(KEY_LAST_CAPTURE_AT, 0L)

    fun getLastCaptureName(): String? = prefs.getString(KEY_LAST_CAPTURE_NAME, null)

    fun setLastCapture(timestamp: Long, displayName: String) {
        prefs.edit()
            .putLong(KEY_LAST_CAPTURE_AT, timestamp)
            .putString(KEY_LAST_CAPTURE_NAME, displayName)
            .apply()
    }

    fun isPrivacyModeEnabled(): Boolean = prefs.getBoolean(KEY_PRIVACY_MODE, true)

    fun setPrivacyModeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PRIVACY_MODE, enabled).apply()
        _privacyModeFlow.value = enabled
    }

    fun getPendingEditRecordId(): Long = prefs.getLong(KEY_PENDING_EDIT_RECORD_ID, -1L)

    fun setPendingEditRecordId(recordId: Long) {
        prefs.edit().putLong(KEY_PENDING_EDIT_RECORD_ID, recordId).apply()
    }

    fun clearPendingEditRecordId() {
        prefs.edit().remove(KEY_PENDING_EDIT_RECORD_ID).apply()
    }

    fun isDailyDigestEnabled(): Boolean = prefs.getBoolean(KEY_DAILY_DIGEST_ENABLED, false)

    fun setDailyDigestEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_DAILY_DIGEST_ENABLED, enabled).apply()
    }

    fun getDailyDigestHour(): Int = prefs.getInt(KEY_DAILY_DIGEST_HOUR, DEFAULT_DAILY_DIGEST_HOUR).coerceIn(0, 23)

    fun getDailyDigestMinute(): Int = prefs.getInt(KEY_DAILY_DIGEST_MINUTE, DEFAULT_DAILY_DIGEST_MINUTE).coerceIn(0, 59)

    fun setDailyDigestTime(hour: Int, minute: Int) {
        prefs.edit()
            .putInt(KEY_DAILY_DIGEST_HOUR, hour.coerceIn(0, 23))
            .putInt(KEY_DAILY_DIGEST_MINUTE, minute.coerceIn(0, 59))
            .apply()
    }

    fun getDailyDigestLastSentDay(): String = prefs.getString(KEY_DAILY_DIGEST_LAST_DAY, "") ?: ""

    fun setDailyDigestLastSentDay(dayKey: String) {
        prefs.edit().putString(KEY_DAILY_DIGEST_LAST_DAY, dayKey).apply()
    }
}
