package com.example.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object ScreenshotStatus {
    const val DETECTED = "DETECTED"
    const val WAITING_FOR_USER = "WAITING_FOR_USER"
    const val SCHEDULED = "SCHEDULED"
    const val KEEP = "KEEP"
    const val SKIPPED = "SKIPPED"
    const val DELETED = "DELETED"
    const val DELETION_FAILED = "DELETION_FAILED"
    const val MISSING = "MISSING"
}

enum class RetentionType(val label: String, val durationMs: Long?) {
    TEN_MIN("10 MIN", 10 * 60 * 1000L),
    ONE_HOUR("1 HOUR", 60 * 60 * 1000L),
    THREE_DAYS("3 DAYS", 3 * 24 * 60 * 60 * 1000L),
    FOURTEEN_DAYS("14 DAYS", 14 * 24 * 60 * 60 * 1000L),
    THIRTY_DAYS("30 DAYS", 30 * 24 * 60 * 60 * 1000L),
    CUSTOM("CUSTOM", null),
    KEEP("KEEP", null),
    SKIP("SKIP", null),
    NONE("NONE", null);

    companion object {
        fun fromString(value: String?): RetentionType {
            if (value == null) return NONE
            if (value.equals("30_days", ignoreCase = true) || value.equals("THIRTY_DAYS", ignoreCase = true)) return THIRTY_DAYS
            if (value.startsWith("CUSTOM", ignoreCase = true)) return CUSTOM
            return entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: NONE
        }
    }
}

enum class CustomTimeUnit(val label: String, val singular: String, val multiplierMs: Long) {
    MINUTES("Minutes", "Minute", 60 * 1000L),
    HOURS("Hours", "Hour", 60 * 60 * 1000L),
    DAYS("Days", "Day", 24 * 60 * 60 * 1000L),
    WEEKS("Weeks", "Week", 7 * 24 * 60 * 60 * 1000L),
    MONTHS("Months", "Month", 30 * 24 * 60 * 60 * 1000L);

    fun toMillis(amount: Long): Long = amount * multiplierMs

    companion object {
        fun fromLabel(label: String): CustomTimeUnit {
            val clean = label.trim().uppercase()
            // Direct enum name match (e.g. MINUTES, HOURS, DAYS, WEEKS, MONTHS)
            entries.firstOrNull { it.name == clean }?.let { return it }

            // Label or singular match (e.g. Minutes, Minute, Hours, Hour, etc.)
            entries.firstOrNull {
                it.label.equals(clean, ignoreCase = true) ||
                it.singular.equals(clean, ignoreCase = true)
            }?.let { return it }

            // Prefix matching mapping to the corresponding unit
            return when {
                clean.startsWith("MIN") && !clean.startsWith("MO") -> MINUTES
                clean.startsWith("HOUR") || clean.startsWith("HR") -> HOURS
                clean.startsWith("DAY") || (clean.startsWith("D") && !clean.startsWith("DEC")) -> DAYS
                clean.startsWith("WEEK") || clean.startsWith("WK") || clean.startsWith("W") -> WEEKS
                clean.startsWith("MONTH") || clean.startsWith("MO") -> MONTHS
                else -> HOURS
            }
        }
    }
}

data class PopupPreset(
    val slot: Int, // 1..4 = Main, 5..8 = Extra
    val amount: Long,
    val unit: CustomTimeUnit,
    val enabled: Boolean = true
) {
    val isMainSlot: Boolean get() = slot in 1..4
    val isExtraSlot: Boolean get() = slot in 5..8
    val durationMs: Long get() = unit.toMillis(amount)

    val buttonLabel: String get() {
        val u = when (unit) {
            CustomTimeUnit.MINUTES -> "MIN"
            CustomTimeUnit.HOURS -> if (amount == 1L) "HOUR" else "HOURS"
            CustomTimeUnit.DAYS -> if (amount == 1L) "DAY" else "DAYS"
            CustomTimeUnit.WEEKS -> if (amount == 1L) "WEEK" else "WEEKS"
            CustomTimeUnit.MONTHS -> if (amount == 1L) "MONTH" else "MONTHS"
        }
        return "$amount $u"
    }

    val fullDisplay: String get() {
        val u = when (unit) {
            CustomTimeUnit.MINUTES -> if (amount == 1L) "Minute" else "Minutes"
            CustomTimeUnit.HOURS -> if (amount == 1L) "Hour" else "Hours"
            CustomTimeUnit.DAYS -> if (amount == 1L) "Day" else "Days"
            CustomTimeUnit.WEEKS -> if (amount == 1L) "Week" else "Weeks"
            CustomTimeUnit.MONTHS -> if (amount == 1L) "Month" else "Months"
        }
        return "$amount $u"
    }

    val customKey: String get() = "CUSTOM_${amount}_${unit.name}"

    fun serialize(): String = "${amount}_${unit.name}_${enabled}"

    fun resolveRetention(): Triple<RetentionType, Long, String?> {
        return when {
            amount == 10L && unit == CustomTimeUnit.MINUTES ->
                Triple(RetentionType.TEN_MIN, durationMs, null)
            amount == 1L && unit == CustomTimeUnit.HOURS ->
                Triple(RetentionType.ONE_HOUR, durationMs, null)
            amount == 3L && unit == CustomTimeUnit.DAYS ->
                Triple(RetentionType.THREE_DAYS, durationMs, null)
            amount == 14L && unit == CustomTimeUnit.DAYS ->
                Triple(RetentionType.FOURTEEN_DAYS, durationMs, null)
            amount == 30L && unit == CustomTimeUnit.DAYS ->
                Triple(RetentionType.THIRTY_DAYS, durationMs, null)
            else -> Triple(RetentionType.CUSTOM, durationMs, customKey)
        }
    }

    companion object {
        fun deserialize(
            slot: Int,
            raw: String?,
            defaultAmount: Long,
            defaultUnit: CustomTimeUnit,
            defaultEnabled: Boolean = true
        ): PopupPreset {
            if (raw.isNullOrBlank()) return PopupPreset(slot, defaultAmount, defaultUnit, defaultEnabled)
            val parts = raw.split("_")
            if (parts.size >= 2) {
                val amt = parts[0].toLongOrNull()?.coerceAtLeast(1L) ?: defaultAmount
                val u = CustomTimeUnit.fromLabel(parts[1])
                val isEnabled = if (slot in 1..4) {
                    true
                } else {
                    parts.getOrNull(2)?.toBooleanStrictOrNull() ?: defaultEnabled
                }
                return PopupPreset(slot, amt, u, isEnabled)
            }
            return PopupPreset(slot, defaultAmount, defaultUnit, defaultEnabled)
        }
    }
}

object RetentionHelper {
    fun formatRetentionDisplay(retentionType: String): String {
        return when {
            retentionType.equals(RetentionType.TEN_MIN.name, ignoreCase = true) -> "10 Minutes"
            retentionType.equals(RetentionType.ONE_HOUR.name, ignoreCase = true) -> "1 Hour"
            retentionType.equals(RetentionType.THREE_DAYS.name, ignoreCase = true) -> "3 Days"
            retentionType.equals(RetentionType.FOURTEEN_DAYS.name, ignoreCase = true) -> "14 Days"
            retentionType.equals(RetentionType.THIRTY_DAYS.name, ignoreCase = true) || retentionType.equals("30_days", ignoreCase = true) -> "30 Days"
            retentionType.equals(RetentionType.KEEP.name, ignoreCase = true) -> "Keep Forever"
            retentionType.equals(RetentionType.SKIP.name, ignoreCase = true) -> "Skipped"
            retentionType.equals(RetentionType.NONE.name, ignoreCase = true) -> "Not Set"
            retentionType.startsWith("custom", ignoreCase = true) -> formatCustomKey(retentionType)
            else -> retentionType
        }
    }

    fun makeCustomKey(amount: Long, unit: CustomTimeUnit): String {
        return "CUSTOM_${amount}_${unit.name}"
    }

    fun parseCustomDurationMs(key: String): Long? {
        if (!key.startsWith("custom", ignoreCase = true)) return null
        val stripped = key.removePrefix("custom_").removePrefix("CUSTOM_").removePrefix("custom").removePrefix("CUSTOM")
        // Check numeric representation
        stripped.toLongOrNull()?.let { return it }
        // Check amount_unit representation (e.g. 20_MINUTES, 3_HOURS, 5_DAYS, 1_MONTHS)
        val parts = stripped.removePrefix("_").split("_")
        if (parts.size >= 2) {
            val amount = parts[0].toLongOrNull() ?: return null
            val unit = CustomTimeUnit.fromLabel(parts[1])
            return unit.toMillis(amount)
        }
        return null
    }

    fun formatCustomKey(key: String): String {
        val ms = parseCustomDurationMs(key)
        if (ms != null) return formatDuration(ms)
        val stripped = key.removePrefix("CUSTOM_").removePrefix("custom_")
        val parts = stripped.split("_")
        if (parts.size >= 2) {
            val amount = parts[0]
            val unitStr = parts[1].lowercase().replaceFirstChar { it.uppercase() }
            return "$amount $unitStr"
        }
        return key
    }

    fun formatDuration(ms: Long): String {
        val seconds = ms / 1000
        val minutes = seconds / 60
        val hours = minutes / 60
        val days = hours / 24
        val weeks = days / 7
        val months = days / 30
        return when {
            months > 0 && days % 30 == 0L -> "$months ${if (months == 1L) "Month" else "Months"}"
            weeks > 0 && days % 7 == 0L -> "$weeks ${if (weeks == 1L) "Week" else "Weeks"}"
            days > 0 && hours % 24 == 0L -> "$days ${if (days == 1L) "Day" else "Days"}"
            hours > 0 && minutes % 60 == 0L -> "$hours ${if (hours == 1L) "Hour" else "Hours"}"
            minutes > 0 && seconds % 60 == 0L -> "$minutes ${if (minutes == 1L) "Minute" else "Minutes"}"
            days > 0 -> "$days Days"
            hours > 0 -> "$hours Hours"
            minutes > 0 -> "$minutes Minutes"
            else -> "$seconds Seconds"
        }
    }
}

@Entity(
    tableName = "screenshot_records",
    indices = [
        Index(value = ["mediaStoreUri"], unique = true),
        Index(value = ["status"]),
        Index(value = ["scheduledDeletionAt"]),
        Index(value = ["detectedAt"])
    ]
)
data class ScreenshotRecord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val mediaStoreUri: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long = 0L,
    val relativePath: String = "",
    val detectedAt: Long = System.currentTimeMillis(),
    val scheduledDeletionAt: Long? = null,
    val retentionType: String = RetentionType.NONE.name,
    val status: String = ScreenshotStatus.DETECTED,
    val deletedAt: Long? = null,
    val failureReason: String? = null,
    val createdByStan: Boolean = false,
    val isLiveDetection: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

val ScreenshotRecord.isMediaStoreVideo: Boolean
    get() = mimeType.startsWith("video/", ignoreCase = true) ||
        mediaStoreUri.contains("/video/", ignoreCase = true)

val ScreenshotRecord.isMediaStoreImage: Boolean
    get() = (mimeType.startsWith("image/", ignoreCase = true) ||
        mediaStoreUri.contains("/images/", ignoreCase = true)) && !isMediaStoreVideo

val ScreenshotRecord.isVideo: Boolean
    get() = isMediaStoreVideo ||
            displayName.endsWith(".mp4", ignoreCase = true) ||
            displayName.endsWith(".webm", ignoreCase = true) ||
            displayName.endsWith(".mkv", ignoreCase = true) ||
            displayName.endsWith(".3gp", ignoreCase = true)

val ScreenshotRecord.mediaTypeLabel: String
    get() = if (isVideo) "Screen recording" else "Screenshot"

/**
 * Single source of truth for whether the optional Edit (crop) button may be enabled on the pop-up.
 * Strictly requires: non-null record, MediaStore image type (not video, not inferred by filename),
 * live detection (not Scan Device / catch-up / backlog), and still WAITING_FOR_USER.
 */
fun canOfferEditInPopup(
    record: ScreenshotRecord?,
    isLiveDetection: Boolean
): Boolean {
    return record != null &&
        isLiveDetection &&
        record.isMediaStoreImage &&
        record.status == ScreenshotStatus.WAITING_FOR_USER
}

