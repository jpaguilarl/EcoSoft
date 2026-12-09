package com.ecosoft.app.domain.sync

import com.ecosoft.app.domain.model.DraftStatus
import com.ecosoft.app.domain.model.ReportDraft
import com.ecosoft.app.domain.repository.DraftRepository
import com.ecosoft.app.domain.repository.ReportRepository
import com.ecosoft.app.domain.repository.SubmitOutcome
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

data class SyncOutcome(
    val status: DraftStatus,
    val errorCode: String? = null,
    val exhausted: Boolean = false,
)

/**
 * One item of the offline queue (§3.2). Classification is centralized here so
 * the worker, the manual retry and tests share exactly one policy.
 */
@Singleton
class SyncReportUseCase @Inject constructor(
    private val drafts: DraftRepository,
    private val reports: ReportRepository,
) {
    /** Overridable in tests; production uses the wall clock. */
    internal var nowProvider: () -> Long = System::currentTimeMillis

    suspend fun sync(draft: ReportDraft): SyncOutcome {
        val image = File(draft.imagePath)
        if (!image.exists()) {
            drafts.updateStatus(
                clientUuid = draft.clientUuid,
                status = DraftStatus.NEEDS_REVIEW,
                error = "La foto de este reporte ya no está en el dispositivo",
                errorCode = "FILE_MISSING",
                attempts = draft.attempts,
            )
            return SyncOutcome(DraftStatus.NEEDS_REVIEW, "FILE_MISSING")
        }

        drafts.updateStatus(
            clientUuid = draft.clientUuid,
            status = DraftStatus.SYNCING,
            attempts = draft.attempts,
            nextAttemptAtEpochMs = null,
        )

        val outcome = try {
            reports.submit(draft)
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) {
                drafts.updateStatus(draft.clientUuid, DraftStatus.QUEUED, attempts = draft.attempts)
            }
            throw cancelled
        }
        return when (outcome) {
            is SubmitOutcome.Created -> {
                drafts.updateStatus(
                    clientUuid = draft.clientUuid,
                    status = DraftStatus.SYNCED,
                    serverReportId = outcome.report.id,
                    attempts = draft.attempts,
                )
                deleteFiles(draft)
                SyncOutcome(DraftStatus.SYNCED)
            }
            is SubmitOutcome.Queued -> retryable(draft, "NETWORK", outcome.message)
            is SubmitOutcome.NeedsReview -> {
                drafts.updateStatus(
                    clientUuid = draft.clientUuid,
                    status = DraftStatus.NEEDS_REVIEW,
                    error = outcome.message,
                    errorCode = "VALIDATION",
                    attempts = draft.attempts,
                )
                SyncOutcome(DraftStatus.NEEDS_REVIEW, "VALIDATION")
            }
            is SubmitOutcome.AuthRequired -> {
                // Pause the queue without losing data: the user must sign in.
                drafts.updateStatus(
                    clientUuid = draft.clientUuid,
                    status = DraftStatus.RETRYABLE,
                    error = outcome.message,
                    errorCode = "AUTH_REQUIRED",
                    attempts = draft.attempts,
                    nextAttemptAtEpochMs = null,
                )
                SyncOutcome(DraftStatus.RETRYABLE, "AUTH_REQUIRED")
            }
            is SubmitOutcome.Failed -> {
                drafts.updateStatus(
                    clientUuid = draft.clientUuid,
                    status = DraftStatus.PERMANENT_FAILURE,
                    error = outcome.message,
                    errorCode = "PERMANENT",
                    attempts = draft.attempts + 1,
                )
                SyncOutcome(DraftStatus.PERMANENT_FAILURE, "PERMANENT", exhausted = true)
            }
        }
    }

    private suspend fun retryable(draft: ReportDraft, code: String, message: String): SyncOutcome {
        val attempts = draft.attempts + 1
        val exhausted = attempts >= MAX_ATTEMPTS
        drafts.updateStatus(
            clientUuid = draft.clientUuid,
            status = DraftStatus.RETRYABLE,
            error = message,
            errorCode = code,
            attempts = attempts,
            nextAttemptAtEpochMs = if (exhausted) null else nowProvider() + backoffMs(attempts),
        )
        return SyncOutcome(DraftStatus.RETRYABLE, code, exhausted)
    }

    private fun deleteFiles(draft: ReportDraft) {
        runCatching { File(draft.imagePath).delete() }
        runCatching { File(draft.thumbPath).delete() }
    }

    companion object {
        const val MAX_ATTEMPTS = 5

        /** 30 s, 60 s, 120 s… capped at 30 minutes. */
        fun backoffMs(attempt: Int): Long {
            val exponent = (attempt - 1).coerceIn(0, 10)
            return (30_000L shl exponent).coerceAtMost(30 * 60_000L)
        }
    }
}
