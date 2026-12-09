package com.ecosoft.app.data.drafts

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DraftReportDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(draft: DraftReportEntity)

    @Query("SELECT * FROM draft_reports WHERE clientUuid = :clientUuid LIMIT 1")
    suspend fun find(clientUuid: String): DraftReportEntity?

    @Query("SELECT * FROM draft_reports WHERE status = :status ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun latestWithStatus(status: String): DraftReportEntity?

    @Query("SELECT * FROM draft_reports WHERE status = :status ORDER BY updatedAtEpochMs DESC LIMIT 1")
    fun observeLatestWithStatus(status: String): Flow<DraftReportEntity?>

    @Query("SELECT * FROM draft_reports WHERE status IN (:statuses) ORDER BY updatedAtEpochMs DESC")
    fun observeWithStatuses(statuses: List<String>): Flow<List<DraftReportEntity>>

    @Query("SELECT * FROM draft_reports WHERE status IN (:statuses) ORDER BY capturedAtEpochMs ASC")
    suspend fun listWithStatuses(statuses: List<String>): List<DraftReportEntity>

    @Query("""
        SELECT * FROM draft_reports
        WHERE attempts < :maxAttempts AND (
            (status IN ('QUEUED','RETRYABLE') AND (status = 'QUEUED' OR COALESCE(lastErrorCode, '') != 'AUTH_REQUIRED')
                AND (nextAttemptAtEpochMs IS NULL OR nextAttemptAtEpochMs <= :now))
            OR (status = 'SYNCING' AND updatedAtEpochMs <= :staleBefore)
        )
        ORDER BY capturedAtEpochMs ASC LIMIT :limit
    """)
    suspend fun dueForSync(now: Long, staleBefore: Long, limit: Int, maxAttempts: Int): List<DraftReportEntity>

    @Query("""
        SELECT EXISTS(SELECT 1 FROM draft_reports WHERE attempts < :maxAttempts AND (
            status IN ('QUEUED', 'SYNCING') OR
            (status = 'RETRYABLE' AND COALESCE(lastErrorCode, '') != 'AUTH_REQUIRED')
        ))
    """)
    suspend fun hasRetryableWork(maxAttempts: Int): Boolean

    @Query("SELECT COUNT(*) FROM draft_reports WHERE status IN (:statuses)")
    fun observeCount(statuses: List<String>): Flow<Int>

    @Query("SELECT COUNT(*) FROM draft_reports WHERE status IN (:statuses)")
    suspend fun count(statuses: List<String>): Int

    @Query("SELECT * FROM draft_reports")
    suspend fun all(): List<DraftReportEntity>

    @Query("SELECT * FROM draft_reports WHERE status = :status AND updatedAtEpochMs < :before")
    suspend fun syncedOlderThan(status: String, before: Long): List<DraftReportEntity>

    @Query("SELECT * FROM draft_reports WHERE userId = :userId AND status IN (:statuses) ORDER BY capturedAtEpochMs ASC")
    suspend fun userQueue(userId: String, statuses: List<String>): List<DraftReportEntity>

    @Query("UPDATE draft_reports SET status = :status, serverReportId = :serverReportId, lastError = :error, lastErrorCode = :errorCode, attempts = :attempts, nextAttemptAtEpochMs = :nextAttemptAt, updatedAtEpochMs = :now WHERE clientUuid = :clientUuid")
    suspend fun updateState(
        clientUuid: String,
        status: String,
        serverReportId: String?,
        error: String?,
        errorCode: String?,
        attempts: Int,
        nextAttemptAt: Long?,
        now: Long,
    )

    @Query("UPDATE draft_reports SET status = :status, attempts = :attempts, nextAttemptAtEpochMs = :nextAttemptAt, updatedAtEpochMs = :now WHERE clientUuid = :clientUuid")
    suspend fun updateStatus(
        clientUuid: String,
        status: String,
        attempts: Int,
        nextAttemptAt: Long?,
        now: Long,
    )

    @Query("DELETE FROM draft_reports WHERE clientUuid = :clientUuid")
    suspend fun delete(clientUuid: String)
}

@Dao
interface CatalogCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun put(entity: CatalogCacheEntity)

    @Query("SELECT * FROM catalog_cache WHERE cacheKey = :key LIMIT 1")
    suspend fun get(key: String): CatalogCacheEntity?
}
