package com.ecosoft.app.data.drafts

import com.ecosoft.app.domain.model.DraftStatus
import com.ecosoft.app.domain.model.ReportDraft
import com.ecosoft.app.domain.repository.DraftRepository
import com.ecosoft.app.domain.repository.QUEUE_STATUSES
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

@Singleton
class RoomDraftRepository @Inject constructor(
    private val dao: DraftReportDao,
) : DraftRepository {

    override suspend fun save(draft: ReportDraft) {
        dao.upsert(DraftMapping.toEntity(draft))
    }

    override suspend fun find(clientUuid: String): ReportDraft? =
        dao.find(clientUuid)?.let(DraftMapping::toDomain)

    override suspend fun latestDraft(): ReportDraft? =
        dao.latestWithStatus(DraftStatus.DRAFT.name)?.let(DraftMapping::toDomain)

    override suspend fun updateStatus(
        clientUuid: String,
        status: DraftStatus,
        serverReportId: String?,
        error: String?,
        errorCode: String?,
        attempts: Int,
        nextAttemptAtEpochMs: Long?,
    ) {
        dao.updateState(
            clientUuid = clientUuid,
            status = status.name,
            serverReportId = serverReportId,
            error = error,
            errorCode = errorCode,
            attempts = attempts,
            nextAttemptAt = nextAttemptAtEpochMs,
            now = System.currentTimeMillis(),
        )
    }

    override fun observeQueue(): Flow<List<ReportDraft>> =
        dao.observeWithStatuses(QUEUE_STATUSES).map { rows ->
            rows.map(DraftMapping::toDomain)
        }

    override fun observePendingCount(): Flow<Int> =
        dao.observeCount(
            listOf(DraftStatus.QUEUED.name, DraftStatus.SYNCING.name, DraftStatus.RETRYABLE.name),
        )

    override suspend fun dueForSync(now: Long, limit: Int, maxAttempts: Int): List<ReportDraft> {
        return dao.dueForSync(now, now - 5 * 60_000, limit, maxAttempts).map(DraftMapping::toDomain)
    }

    override suspend fun hasRetryableWork(maxAttempts: Int): Boolean = dao.hasRetryableWork(maxAttempts)

    override suspend fun syncedOlderThan(before: Long): List<ReportDraft> =
        dao.syncedOlderThan(DraftStatus.SYNCED.name, before).map(DraftMapping::toDomain)

    override suspend fun resetForRetry(clientUuid: String) {
        dao.updateStatus(
            clientUuid = clientUuid,
            status = DraftStatus.QUEUED.name,
            attempts = 0,
            nextAttemptAt = null,
            now = System.currentTimeMillis(),
        )
    }

    override suspend fun delete(clientUuid: String) {
        dao.delete(clientUuid)
    }

    override suspend fun all(): List<ReportDraft> = dao.all().map(DraftMapping::toDomain)

    override suspend fun pendingCount(): Int = dao.count(
        listOf(DraftStatus.QUEUED.name, DraftStatus.SYNCING.name, DraftStatus.RETRYABLE.name),
    )
}
