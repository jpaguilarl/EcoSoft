package com.ecosoft.app.ui.municipal

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.domain.model.InboxCounts
import com.ecosoft.app.domain.model.MunicipalFilters
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportCategory
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.domain.model.SensitiveZone
import com.ecosoft.app.domain.repository.CatalogRepository
import com.ecosoft.app.domain.repository.MunicipalRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

data class InboxUiState(
    val items: List<ReportSummary> = emptyList(),
    val counts: InboxCounts = InboxCounts(),
    val filters: MunicipalFilters = MunicipalFilters(),
    val categories: List<ReportCategory> = emptyList(),
    val zones: List<SensitiveZone> = emptyList(),
    val municipality: String? = null,
    val loading: Boolean = true,
    val loadingMore: Boolean = false,
    val page: Int = 0,
    val total: Int = 0,
    val endReached: Boolean = false,
    val error: String? = null,
)

/** Prioritized municipal inbox (D7-T2/T3). */
@HiltViewModel
class MunicipalInboxViewModel @Inject constructor(
    private val repository: MunicipalRepository,
    private val catalogRepository: CatalogRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {

    private val _state = MutableStateFlow(
        InboxUiState(filters = restoreFilters()),
    )
    val state: StateFlow<InboxUiState> = _state.asStateFlow()
    private var pageLoad: Job? = null

    init {
        viewModelScope.launch {
            val catalog = runCatching { catalogRepository.load() }.getOrNull()
            _state.update { it.copy(categories = catalog?.categories.orEmpty()) }
        }
        viewModelScope.launch {
            val zones = runCatching { repository.zones() }.getOrNull().orEmpty()
                .filter(SensitiveZone::isActive)
            val municipality = runCatching { repository.assignedDistrictName() }.getOrNull()
            _state.update { it.copy(zones = zones, municipality = municipality) }
        }
        loadPage(reset = true)
    }

    fun refresh() = loadPage(reset = true)

    fun refreshOnResume() {
        if (!_state.value.loading) refresh()
    }

    fun loadMore() {
        val current = _state.value
        if (current.loading || current.loadingMore || current.endReached || current.error != null) return
        loadPage(reset = false)
    }

    private fun loadPage(reset: Boolean) {
        val current = _state.value
        pageLoad?.cancel()
        _state.update {
            it.copy(
                loading = reset,
                loadingMore = !reset,
                error = if (reset) null else it.error,
            )
        }
        pageLoad = viewModelScope.launch {
            val page = if (reset) 1 else current.page + 1
            runCatching {
                repository.prioritized(current.filters, page, PAGE_SIZE)
            }.onSuccess { result ->
                ensureActive()
                _state.update { state ->
                    val merged = if (reset) {
                        result.items
                    } else {
                        (state.items + result.items).distinctBy { it.id }
                    }
                    state.copy(
                        items = merged,
                        counts = result.counts,
                        page = result.page,
                        total = result.total,
                        loading = false,
                        loadingMore = false,
                        endReached = merged.size >= result.total || result.items.isEmpty(),
                        error = null,
                    )
                }
            }.onFailure { error ->
                if (error is CancellationException) throw error
                ensureActive()
                _state.update {
                    it.copy(
                        loading = false,
                        loadingMore = false,
                        error = error.toMessage(),
                    )
                }
            }
        }
    }

    fun applyFilters(filters: MunicipalFilters) {
        if (_state.value.filters == filters && _state.value.error == null) return
        persistFilters(filters)
        _state.update { it.copy(filters = filters, items = emptyList(), page = 0, endReached = false) }
        loadPage(reset = true)
    }

    fun togglePriority(priority: Priority) {
        val filters = _state.value.filters
        val next = filters.priorities.toMutableSet().apply {
            if (!add(priority)) remove(priority)
        }
        applyFilters(filters.copy(priorities = next))
    }

    fun clearFilters() = applyFilters(MunicipalFilters())

    private fun restoreFilters(): MunicipalFilters {
        fun set(key: String): Set<String> =
            savedState.get<String>(key)?.split(',')?.filter { it.isNotBlank() }?.toSet().orEmpty()
        val priorities = set(KEY_PRIORITIES).mapNotNull { wire ->
            when (wire) {
                "alta" -> Priority.HIGH
                "media" -> Priority.MEDIUM
                "baja" -> Priority.LOW
                else -> null
            }
        }.toSet()
        val statuses = set(KEY_STATUSES).mapNotNull { wire ->
            when (wire) {
                "pendiente" -> ReportStatus.PENDING
                "en_atencion" -> ReportStatus.IN_ATTENTION
                "resuelto" -> ReportStatus.RESOLVED
                else -> null
            }
        }.toSet()
        val from = savedState.get<Long>(KEY_FROM)
        val to = savedState.get<Long>(KEY_TO)
        return MunicipalFilters(
            priorities = priorities,
            statuses = if (savedState.contains(KEY_STATUSES)) {
                statuses
            } else {
                setOf(ReportStatus.PENDING, ReportStatus.IN_ATTENTION)
            },
            streams = set(KEY_STREAMS),
            categoryId = savedState.get<Int>(KEY_CATEGORY),
            fromEpochMs = from,
            toEpochMs = to,
            zoneId = savedState.get<String>(KEY_ZONE),
        )
    }

    private fun persistFilters(filters: MunicipalFilters) {
        savedState[KEY_PRIORITIES] = filters.priorities.joinToString(",") { priorityWire(it) }
        savedState[KEY_STATUSES] = filters.statuses.joinToString(",") { statusWire(it) }
        savedState[KEY_STREAMS] = filters.streams.joinToString(",")
        savedState[KEY_CATEGORY] = filters.categoryId
        savedState[KEY_FROM] = filters.fromEpochMs
        savedState[KEY_TO] = filters.toEpochMs
        savedState[KEY_ZONE] = filters.zoneId
    }

    companion object {
        const val PAGE_SIZE = 20
        private const val KEY_PRIORITIES = "inbox.priorities"
        private const val KEY_STATUSES = "inbox.statuses"
        private const val KEY_STREAMS = "inbox.streams"
        private const val KEY_CATEGORY = "inbox.category"
        private const val KEY_FROM = "inbox.from"
        private const val KEY_TO = "inbox.to"
        private const val KEY_ZONE = "inbox.zone"

        fun dateWindow(days: Int): Pair<Long, Long> {
            val now = System.currentTimeMillis()
            return (now - TimeUnit.DAYS.toMillis(days.toLong())) to now
        }
    }
}

private fun priorityWire(priority: Priority): String = when (priority) {
    Priority.HIGH -> "alta"
    Priority.MEDIUM -> "media"
    Priority.LOW -> "baja"
}

private fun statusWire(status: ReportStatus): String = when (status) {
    ReportStatus.PENDING -> "pendiente"
    ReportStatus.IN_ATTENTION -> "en_atencion"
    ReportStatus.RESOLVED -> "resuelto"
}

fun Throwable.toMessage(): String = when (this) {
    is DomainError.Network -> "Sin conexión. Revisa tu red e inténtalo de nuevo."
    is DomainError.Timeout -> "La consulta tardó demasiado. Reintenta."
    is DomainError.Api -> detail ?: "No pudimos cargar la bandeja."
    else -> "No pudimos cargar la bandeja."
}
