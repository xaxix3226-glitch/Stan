package com.example.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface ScreenshotDao {

    @Query("SELECT * FROM screenshot_records ORDER BY detectedAt DESC")
    fun getAllFlow(): Flow<List<ScreenshotRecord>>

    @Query("SELECT * FROM screenshot_records WHERE status = :status ORDER BY detectedAt DESC")
    fun getByStatusFlow(status: String): Flow<List<ScreenshotRecord>>

    @Query("SELECT * FROM screenshot_records WHERE status = 'SCHEDULED' ORDER BY scheduledDeletionAt ASC")
    fun getScheduledFlow(): Flow<List<ScreenshotRecord>>

    @Query("SELECT * FROM screenshot_records WHERE status = 'KEEP' ORDER BY detectedAt DESC")
    fun getKeptFlow(): Flow<List<ScreenshotRecord>>

    @Query("SELECT * FROM screenshot_records WHERE status = 'DELETED' ORDER BY deletedAt DESC")
    fun getDeletedFlow(): Flow<List<ScreenshotRecord>>

    @Query("SELECT * FROM screenshot_records WHERE status IN ('DELETED', 'DELETION_FAILED', 'MISSING') ORDER BY updatedAt DESC")
    fun getHistoryFlow(): Flow<List<ScreenshotRecord>>

    @Query("SELECT * FROM screenshot_records WHERE status = 'SCHEDULED' AND scheduledDeletionAt <= :maxTime ORDER BY scheduledDeletionAt ASC")
    fun getExpiringSoonFlow(maxTime: Long): Flow<List<ScreenshotRecord>>

    @Query("SELECT * FROM screenshot_records WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): ScreenshotRecord?

    @Query("SELECT * FROM screenshot_records WHERE mediaStoreUri = :uri LIMIT 1")
    suspend fun getByUri(uri: String): ScreenshotRecord?

    @Query("SELECT * FROM screenshot_records WHERE displayName = :displayName LIMIT 1")
    suspend fun getByDisplayName(displayName: String): ScreenshotRecord?

    @Query("SELECT * FROM screenshot_records WHERE status IN ('SCHEDULED', 'WAITING_FOR_USER') AND scheduledDeletionAt IS NOT NULL AND scheduledDeletionAt <= :currentTime ORDER BY scheduledDeletionAt ASC")
    suspend fun getPendingDeletions(currentTime: Long): List<ScreenshotRecord>

    @Query(
        "SELECT * FROM screenshot_records WHERE " +
        "((status IN ('SCHEDULED', 'WAITING_FOR_USER') AND scheduledDeletionAt IS NOT NULL AND scheduledDeletionAt <= :currentTime) " +
        "OR (status = 'DELETION_FAILED' AND scheduledDeletionAt IS NOT NULL AND scheduledDeletionAt <= :currentTime AND updatedAt <= :retryBefore)) " +
        "ORDER BY scheduledDeletionAt ASC"
    )
    suspend fun getPendingDeletionsWithRetry(currentTime: Long, retryBefore: Long): List<ScreenshotRecord>

    @Query("SELECT * FROM screenshot_records WHERE status = 'WAITING_FOR_USER' ORDER BY detectedAt DESC")
    suspend fun getWaitingForUser(): List<ScreenshotRecord>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(record: ScreenshotRecord): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(records: List<ScreenshotRecord>): List<Long>

    @Update
    suspend fun update(record: ScreenshotRecord)

    @Delete
    suspend fun delete(record: ScreenshotRecord)

    @Query("DELETE FROM screenshot_records WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM screenshot_records WHERE status IN ('DELETED', 'MISSING')")
    suspend fun clearCompletedHistory()

    @Query("SELECT COUNT(*) FROM screenshot_records WHERE status = 'SCHEDULED'")
    fun getScheduledCountFlow(): Flow<Int>

    @Query("SELECT COUNT(*) FROM screenshot_records WHERE status = 'KEEP'")
    fun getKeptCountFlow(): Flow<Int>

    @Query("SELECT COUNT(*) FROM screenshot_records WHERE status = 'DELETED'")
    fun getCleanedCountFlow(): Flow<Int>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM screenshot_records WHERE status = 'DELETED'")
    fun getTotalCleanedBytesFlow(): Flow<Long>

    @Query("SELECT COUNT(*) FROM screenshot_records WHERE status = 'DELETED' AND deletedAt >= :startOfWeek")
    fun getCleanedThisWeekFlow(startOfWeek: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM screenshot_records WHERE status = 'DELETED' AND deletedAt >= :sinceTimestamp")
    fun getCleanedCountSinceFlow(sinceTimestamp: Long): Flow<Int>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM screenshot_records WHERE status = 'DELETED' AND deletedAt >= :sinceTimestamp")
    fun getCleanedBytesSinceFlow(sinceTimestamp: Long): Flow<Long>

    @Query("SELECT * FROM screenshot_records WHERE status = 'DELETED' ORDER BY deletedAt DESC LIMIT :limit")
    fun getRecentlyCleanedFlow(limit: Int = 5): Flow<List<ScreenshotRecord>>

    @Query("SELECT COUNT(*) FROM screenshot_records")
    fun getTotalTrackedCountFlow(): Flow<Int>

    @Query(
        "SELECT " +
            "strftime('%Y-%m-%d', deletedAt / 1000, 'unixepoch', 'localtime') AS dayKey, " +
            "COALESCE(SUM(COALESCE(sizeBytes, 0)), 0) AS totalBytes, " +
            "COUNT(*) AS itemCount " +
        "FROM screenshot_records " +
        "WHERE status = 'DELETED' " +
            "AND deletedAt IS NOT NULL " +
            "AND deletedAt >= :sinceTimestamp " +
        "GROUP BY dayKey " +
        "ORDER BY dayKey ASC"
    )
    fun getDailyCleanedStatsSinceFlow(sinceTimestamp: Long): Flow<List<DailyCleanedStatRow>>

    @Query(
        "SELECT " +
            "COUNT(*) AS totalItems, " +
            "COALESCE(SUM(COALESCE(sizeBytes, 0)), 0) AS totalBytes, " +
            "COALESCE(SUM(CASE WHEN LOWER(mimeType) LIKE 'video/%' OR LOWER(mediaStoreUri) LIKE '%/video/%' THEN 0 ELSE 1 END), 0) AS screenshotCount, " +
            "COALESCE(SUM(CASE WHEN LOWER(mimeType) LIKE 'video/%' OR LOWER(mediaStoreUri) LIKE '%/video/%' THEN 1 ELSE 0 END), 0) AS recordingCount, " +
            "AVG(CASE WHEN deletedAt IS NOT NULL AND deletedAt >= detectedAt THEN (deletedAt - detectedAt) ELSE NULL END) AS avgLifetimeMs " +
        "FROM screenshot_records " +
        "WHERE status = 'DELETED' " +
            "AND deletedAt IS NOT NULL " +
            "AND (:sinceTimestamp <= 0 OR deletedAt >= :sinceTimestamp)"
    )
    fun getCleanedSummaryFlow(sinceTimestamp: Long): Flow<CleanedPeriodSummaryRow>

    @Query(
        "SELECT " +
            "COUNT(*) AS totalItems, " +
            "COALESCE(SUM(CASE WHEN LOWER(mimeType) LIKE 'video/%' OR LOWER(mediaStoreUri) LIKE '%/video/%' THEN 0 ELSE 1 END), 0) AS screenshotCount, " +
            "COALESCE(SUM(CASE WHEN LOWER(mimeType) LIKE 'video/%' OR LOWER(mediaStoreUri) LIKE '%/video/%' THEN 1 ELSE 0 END), 0) AS recordingCount " +
        "FROM screenshot_records " +
        "WHERE status = 'SCHEDULED' " +
            "AND scheduledDeletionAt IS NOT NULL " +
            "AND scheduledDeletionAt <= :maxDeletionAt"
    )
    suspend fun getExpiringDigestCounts(maxDeletionAt: Long): ExpiringDigestCountRow
}

data class DailyCleanedStatRow(
    val dayKey: String,
    val totalBytes: Long,
    val itemCount: Int
)

data class CleanedPeriodSummaryRow(
    val totalItems: Int = 0,
    val totalBytes: Long = 0L,
    val screenshotCount: Int = 0,
    val recordingCount: Int = 0,
    val avgLifetimeMs: Double? = null
)

data class ExpiringDigestCountRow(
    val totalItems: Int = 0,
    val screenshotCount: Int = 0,
    val recordingCount: Int = 0
)
