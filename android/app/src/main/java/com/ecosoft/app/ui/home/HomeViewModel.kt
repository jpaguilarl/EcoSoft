package com.ecosoft.app.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.session.SessionManager
import com.ecosoft.app.core.network.CitizenActivity
import com.ecosoft.app.core.network.RewardsApi
import kotlinx.coroutines.CancellationException
import com.ecosoft.app.domain.model.ReportCategory
import com.ecosoft.app.domain.model.ReportDraft
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.domain.model.User
import com.ecosoft.app.domain.repository.CatalogRepository
import com.ecosoft.app.domain.repository.DraftRepository
import com.ecosoft.app.domain.repository.NotificationsRepository
import com.ecosoft.app.domain.repository.ReportsQueryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeUiState(
    val user: User? = null,
    val recent: List<ReportSummary> = emptyList(),
    val categoryChips: List<ReportCategory> = emptyList(),
    val pendingDraft: ReportDraft? = null,
    val unreadCount: Int = 0,
    val activity: CitizenActivity? = null,
    val loading: Boolean = true,
    val error: String? = null,
)

/** Home = greeting + CTA + last 3 reports + catalog chips (D5-T8). */
@HiltViewModel
class HomeViewModel @Inject constructor(
    private val sessionManager: SessionManager,
    private val drafts: DraftRepository,
    private val reports: ReportsQueryRepository,
    private val catalogRepository: CatalogRepository,
    private val notifications: NotificationsRepository,
    private val rewards: RewardsApi,
) : ViewModel() {

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            sessionManager.currentUser.collect { user ->
                _state.update { previous ->
                    previous.copy(user = user, activity = previous.activity.takeIf { previous.user?.id == user?.id })
                }
            }
        }
        viewModelScope.launch {
            _state.update { it.copy(pendingDraft = drafts.latestDraft()) }
        }
        refresh()
    }

    /** Warm refresh on return: badge, recent reports and pending draft, no spinner. */
    fun refreshUnread() {
        viewModelScope.launch { refreshActivity() }
        viewModelScope.launch {
            val unread = runCatching { notifications.unreadCount() }.getOrNull()
            val recent = runCatching { reports.myReports(page = 1, pageSize = 3) }.getOrNull()
            val draftResult = runCatching { drafts.latestDraft() }
            _state.update { current ->
                current.copy(
                    unreadCount = unread ?: current.unreadCount,
                    recent = recent?.items ?: current.recent,
                    pendingDraft = if (draftResult.isSuccess) {
                        draftResult.getOrNull()
                    } else {
                        current.pendingDraft
                    },
                )
            }
        }
    }

    private suspend fun refreshActivity() {
        val userId = sessionManager.currentUser.value?.id ?: return
        val result = try {
            rewards.summary().body()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (result != null && sessionManager.currentUser.value?.id == userId) {
            _state.update { it.copy(activity = result) }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            val recentResult = runCatching { reports.myReports(page = 1, pageSize = 3) }
            val catalogResult = runCatching { catalogRepository.load() }
            val unreadResult = runCatching { notifications.unreadCount() }
            _state.update { current ->
                current.copy(
                    recent = recentResult.getOrNull()?.items ?: current.recent,
                    categoryChips = catalogResult.getOrNull()?.categories
                        ?.sortedBy { it.referencePriority.ordinal }
                        ?.take(6)
                        ?: current.categoryChips,
                    unreadCount = unreadResult.getOrDefault(current.unreadCount),
                    loading = false,
                    error = if (recentResult.isFailure && current.recent.isEmpty()) {
                        "No pudimos cargar tus reportes recientes."
                    } else {
                        null
                    },
                )
            }
        }
    }
}
