package com.ecosoft.app.ui.reports

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.domain.map.ReportGrouping
import com.ecosoft.app.domain.map.ReportMonthGroup
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.domain.model.DraftStatus
import com.ecosoft.app.domain.model.ReportDraft
import com.ecosoft.app.domain.repository.DraftRepository
import com.ecosoft.app.domain.repository.ReportsQueryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MyReportsUiState(
    val reports: List<ReportSummary> = emptyList(),
    val groups: List<ReportMonthGroup> = emptyList(),
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
    val favoriteIds: Set<String> = emptySet(),
    val pending: List<ReportDraft> = emptyList(),
    val page: Int = 0,
    val total: Int = 0,
    val endReached: Boolean = false,
    val status: com.ecosoft.app.domain.model.ReportStatus? = null,
)

/** Paginated history grouped by month with de-duplication (D5-T6). */
@HiltViewModel
class MyReportsViewModel @Inject constructor(
    private val repository: ReportsQueryRepository,
    drafts: DraftRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(MyReportsUiState())
    val state: StateFlow<MyReportsUiState> = _state.asStateFlow()
    private val seen = mutableSetOf<String>()
    private var firstResumeSkipped = false
    private var pageLoad: kotlinx.coroutines.Job? = null

    init {
        loadPage(reset = true)
        viewModelScope.launch {
            drafts.observeQueue().collect { queue ->
                _state.update {
                    it.copy(
                        pending = queue.filter { draft ->
                            draft.status != DraftStatus.SYNCED
                        },
                    )
                }
            }
        }
    }

    fun refresh() {
        if (_state.value.refreshing) return
        _state.update { it.copy(refreshing = true) }
        loadPage(reset = true, refreshing = true)
    }

    /**
     * Called on every ON_RESUME. The initial load already happens in [init],
     * so the first resume is skipped; later ones refresh silently so a status
     * changed elsewhere (notifications, municipal actions) shows up on return.
     * The flag lives in the ViewModel because the screen leaves composition
     * while the detail is open.
     */
    fun onResumed() {
        if (!firstResumeSkipped) {
            firstResumeSkipped = true
            return
        }
        refresh()
    }

    fun loadMore() {
        val current = _state.value
        if (current.loading || current.loadingMore || current.endReached || current.error != null) return
        _state.update { it.copy(loadingMore = true) }
        loadPage(reset = false)
    }

    fun retry() {
        _state.update { it.copy(error = null) }
        loadPage(reset = true)
    }

    fun filterByStatus(status: com.ecosoft.app.domain.model.ReportStatus?) {
        if (_state.value.status == status) return
        _state.update { it.copy(status = status, reports = emptyList(), groups = emptyList(), loading = true, page = 0) }
        loadPage(reset = true)
    }

    private fun loadPage(reset: Boolean, refreshing: Boolean = false) {
        if (reset) pageLoad?.cancel()
        pageLoad = viewModelScope.launch {
            val nextPage = if (reset) 1 else _state.value.page + 1
            try {
                val page = repository.myReports(nextPage, PAGE_SIZE, _state.value.status)
                if (reset) seen.clear()
                val fresh = page.items.filter { seen.add(it.id) }
                val merged = if (reset) fresh else _state.value.reports + fresh
                _state.update {
                    it.copy(
                        reports = merged,
                        groups = ReportGrouping.byMonth(merged),
                        page = page.page,
                        total = page.total,
                        loading = false,
                        loadingMore = false,
                        refreshing = refreshing && false,
                        error = null,
                        endReached = merged.size >= page.total || page.items.isEmpty(),
                    )
                }
            } catch (error: DomainError) {
                _state.update {
                    it.copy(
                        loading = false,
                        loadingMore = false,
                        refreshing = false,
                        error = when (error) {
                            is DomainError.Network, is DomainError.Timeout ->
                                "Sin conexión. Revisa tu internet e inténtalo de nuevo."
                            else -> "No pudimos cargar tus reportes."
                        },
                    )
                }
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 20
    }
}
