package com.ecosoft.app.domain.repository

import com.ecosoft.app.domain.model.DraftStatus
import com.ecosoft.app.domain.model.ReportDraft
import kotlinx.coroutines.flow.Flow

/** Statuses that belong to the offline queue (D6). */
val QUEUE_STATUSES = listOf(
    DraftStatus.QUEUED.name,
    DraftStatus.SYNCING.name,
    DraftStatus.RETRYABLE.name,
    DraftStatus.NEEDS_REVIEW.name,
    DraftStatus.PERMANENT_FAILURE.name,
)

/** Persistence of in-progress and queued reports (D4 + D6). */
interface DraftRepository {
    suspend fun save(draft: ReportDraft)
    suspend fun find(clientUuid: String): ReportDraft?
    suspend fun latestDraft(): ReportDraft?

    suspend fun updateStatus(
        clientUuid: String,
        status: DraftStatus,
        serverReportId: String? = null,
        error: String? = null,
        errorCode: String? = null,
        attempts: Int = 0,
        nextAttemptAtEpochMs: Long? = null,
    )

    /** Live queue for the pending screen, newest first. */
    fun observeQueue(): Flow<List<ReportDraft>>

    /** Count shown by the offline banner (queued + syncing + retryable). */
    fun observePendingCount(): Flow<Int>

    /** Oldest drafts that are due now and still under the attempt cap. */
    suspend fun dueForSync(now: Long, limit: Int, maxAttempts: Int): List<ReportDraft>
    suspend fun hasRetryableWork(maxAttempts: Int): Boolean = false

    suspend fun syncedOlderThan(before: Long): List<ReportDraft>

    suspend fun resetForRetry(clientUuid: String)

    suspend fun delete(clientUuid: String)

    suspend fun all(): List<ReportDraft>

    suspend fun pendingCount(): Int
}
