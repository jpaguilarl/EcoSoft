package com.ecosoft.app.ui.splash

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.session.SessionManager
import com.ecosoft.app.domain.model.SessionState
import com.ecosoft.app.domain.model.UserRole
import com.ecosoft.app.domain.repository.DraftRepository
import com.ecosoft.app.domain.repository.QUEUE_STATUSES
import com.ecosoft.app.data.sync.SyncTrigger
import kotlinx.coroutines.flow.distinctUntilChangedBy
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** App-level session observer for the navigation shell (D2-T11). */
@HiltViewModel
class AppViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val drafts: DraftRepository,
    private val syncTrigger: SyncTrigger,
) : ViewModel() {

    val sessionState: StateFlow<SessionState> = sessionManager.state

    /** Warm-app deep-link events (D8): notification/deep link while logged in. */
    val deepLinkReport: StateFlow<String?> = sessionManager.deepLinkReport

    init {
        viewModelScope.launch {
            sessionManager.currentUser.distinctUntilChangedBy { it?.id }.collect { user ->
                if (user?.role == UserRole.CITIZEN) {
                    drafts.resumeAfterLogin(user.id)
                    syncTrigger.enqueue()
                }
            }
        }
    }

    suspend fun hasUnownedReports(): Boolean =
        drafts.all().any { it.userId == null && it.status.name in QUEUE_STATUSES }

    /** Reads the persisted session once; never blocks on the network. */
    fun restore() {
        viewModelScope.launch { sessionManager.restore() }
    }

    /** Returns and clears the pending deep-link report id, if any. */
    fun consumePendingReportId(): String? = sessionManager.consumePendingReportId()
}
