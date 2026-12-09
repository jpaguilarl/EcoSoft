package com.ecosoft.app.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.ecosoft.app.domain.model.DraftStatus
import com.ecosoft.app.domain.repository.DraftRepository
import com.ecosoft.app.domain.sync.SyncReportUseCase
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import java.io.File

/**
 * Processes up to 10 due drafts oldest-first, cooperatively cancellable, and
 * only asks WorkManager to retry when something is still retryable (5xx/network).
 */
@HiltWorker
class ReportSyncWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val useCase: SyncReportUseCase,
    private val drafts: DraftRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val due = drafts.dueForSync(
            now = System.currentTimeMillis(),
            limit = MAX_PER_RUN,
            maxAttempts = SyncReportUseCase.MAX_ATTEMPTS,
        )
        if (due.isEmpty()) return nextResult()

        val notifications = SyncNotifications(applicationContext)
        val totalBytes = due.sumOf { draft ->
            runCatching { File(draft.imagePath).length() }.getOrDefault(0L)
        }
        val showProgress = due.size > 1 || totalBytes > LARGE_FILE_BYTES
        if (showProgress) notifications.show(due.size)

        var retryable = false
        try {
            for (draft in due) {
                if (isStopped) return Result.retry()
                val outcome = useCase.sync(draft)
                if (outcome.status == DraftStatus.RETRYABLE &&
                    outcome.errorCode != AUTH_REQUIRED &&
                    !outcome.exhausted
                ) {
                    retryable = true
                }
            }
        } finally {
            notifications.cancel()
        }
        return if (retryable) Result.retry() else nextResult()
    }

    private suspend fun nextResult(): Result =
        if (drafts.hasRetryableWork(SyncReportUseCase.MAX_ATTEMPTS)) Result.retry() else Result.success()

    private companion object {
        const val MAX_PER_RUN = 10
        const val LARGE_FILE_BYTES = 4L * 1024 * 1024
        const val AUTH_REQUIRED = "AUTH_REQUIRED"
    }
}
