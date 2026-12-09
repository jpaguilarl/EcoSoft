package com.ecosoft.app.ui.capture

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.data.location.LocationProvider
import com.ecosoft.app.data.sync.SyncTrigger
import com.ecosoft.app.data.vision.ImageLabelerClient
import com.ecosoft.app.data.vision.LabelCategoryMapper
import com.ecosoft.app.domain.capture.CaptureDraftValidator
import com.ecosoft.app.domain.model.CategorySuggestion
import com.ecosoft.app.domain.model.CreatedReport
import com.ecosoft.app.domain.model.DetectedLabel
import com.ecosoft.app.domain.model.DraftStatus
import com.ecosoft.app.domain.model.GeoPoint
import com.ecosoft.app.domain.model.ReportCategory
import com.ecosoft.app.domain.model.ReportDraft
import com.ecosoft.app.domain.model.Severity
import com.ecosoft.app.domain.repository.Catalog
import com.ecosoft.app.domain.repository.CatalogRepository
import com.ecosoft.app.domain.repository.DraftRepository
import com.ecosoft.app.domain.repository.ReportRepository
import com.ecosoft.app.domain.repository.SubmitOutcome
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeoutException

data class ConfirmUiState(
    val loading: Boolean = true,
    val draft: ReportDraft? = null,
    val catalog: Catalog? = null,
    val catalogError: String? = null,
    val labeling: Boolean = false,
    val labels: List<DetectedLabel> = emptyList(),
    val suggestions: List<CategorySuggestion> = emptyList(),
    val aiUnavailable: Boolean = false,
    val location: GeoPoint? = null,
    val locationLoading: Boolean = false,
    val locationError: String? = null,
    val sending: Boolean = false,
    val formError: String? = null,
    val created: CreatedReport? = null,
    val queued: Boolean = false,
) {
    val selectedCategory: ReportCategory?
        get() = catalog?.categories?.firstOrNull { it.id == draft?.categoryId }

    val hasLocation: Boolean
        get() = CaptureDraftValidator.validateLocation(draft?.latitude, draft?.longitude) == null

    val canSubmit: Boolean
        get() = draft != null &&
            draft.categoryId != null &&
            hasLocation &&
            !sending
}

/**
 * Confirm step (D4-T3/T4/T5/T6): catalog + ML Kit + location in parallel,
 * editable category/severity/notes, and the presign→PUT→POST submit flow.
 */
@HiltViewModel
class ConfirmReportViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val drafts: DraftRepository,
    private val catalogRepository: CatalogRepository,
    private val labeler: ImageLabelerClient,
    private val locationProvider: LocationProvider,
    private val reportRepository: ReportRepository,
    private val syncTrigger: SyncTrigger,
) : ViewModel() {

    private val draftId: String = savedStateHandle["draftId"] ?: ""
    private val mapper = LabelCategoryMapper()
    private val draftWrites = Mutex()
    private var locationJob: Job? = null

    private val _state = MutableStateFlow(ConfirmUiState())
    val state: StateFlow<ConfirmUiState> = _state.asStateFlow()

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            val draft = drafts.find(draftId)
            if (draft == null) {
                _state.update { it.copy(loading = false, formError = "No encontramos el borrador") }
                return@launch
            }
            _state.update { it.copy(draft = draft, loading = false) }
            if (!_state.value.hasLocation) refreshLocation()
            val catalogJob = async { loadCatalog() }
            val labelsJob = async { runLabeling(draft.imagePath) }
            val catalog = catalogJob.await()
            val labels = labelsJob.await()
            _state.update { current ->
                current.copy(
                    labels = labels,
                    suggestions = mapper.suggest(labels, catalog?.categories.orEmpty()),
                    aiUnavailable = labels.isEmpty(),
                )
            }
            if (labels.isNotEmpty()) editDraft { it.copy(aiLabels = labels, aiSuggested = true) }
        }
    }

    private suspend fun loadCatalog(): Catalog? = try {
        catalogRepository.load().also { catalog ->
            _state.update { it.copy(catalog = catalog, catalogError = null) }
        }
    } catch (error: DomainError) {
        _state.update {
            it.copy(
                catalogError = "No pudimos cargar el catálogo. Revisa tu conexión e inténtalo de nuevo.",
            )
        }
        null
    }

    private suspend fun runLabeling(path: String): List<DetectedLabel> {
        _state.update { it.copy(labeling = true) }
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val labels = try {
            labeler.label(path)
        } catch (error: TimeoutException) {
            android.util.Log.e("EcoCapture", "ML Kit timed out after 8 s", error)
            emptyList()
        } catch (error: Exception) {
            android.util.Log.e(
                "EcoCapture",
                "ML Kit failed: ${error.javaClass.simpleName}: ${error.message}",
                error,
            )
            emptyList()
        }
        _state.update { it.copy(labeling = false) }
        if (com.ecosoft.app.BuildConfig.DEBUG) {
            android.util.Log.i(
                "EcoCapture",
                "mlKit labels=${labels.size} durationMs=${android.os.SystemClock.elapsedRealtime() - startedAt}",
            )
        }
        return labels
    }

    fun retryCatalog() {
        viewModelScope.launch { loadCatalog() }
    }

    fun refreshLocation() {
        if (_state.value.draft == null || _state.value.sending) return
        locationJob?.cancel()
        _state.update { it.copy(locationLoading = true, locationError = null) }
        locationJob = viewModelScope.launch {
            val location = withTimeoutOrNull(15_000) {
                try {
                    locationProvider.current()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
            if (location == null) {
                _state.update {
                    it.copy(
                        locationLoading = false,
                        locationError = "No encontramos tu ubicación por GPS. Puedes marcar el punto en el mapa.",
                    )
                }
                return@launch
            }
            saveLocation(location.latitude, location.longitude, location.accuracyM)
            _state.update {
                it.copy(location = location, locationLoading = false)
            }
        }
    }

    fun selectLocation(latitude: Double, longitude: Double) {
        if (_state.value.sending || CaptureDraftValidator.validateLocation(latitude, longitude) != null) return
        locationJob?.cancel()
        saveLocation(latitude, longitude, accuracyM = null)
        _state.update {
            it.copy(location = null, locationLoading = false, locationError = null)
        }
    }

    private fun saveLocation(latitude: Double, longitude: Double, accuracyM: Float?) {
        editDraft { it.copy(latitude = latitude, longitude = longitude, accuracyM = accuracyM) }
    }

    fun selectCategory(category: ReportCategory) {
        editDraft {
            it.copy(categoryId = category.id, categorySlug = category.slug, severity = category.defaultSeverity)
        }
    }

    fun selectSeverity(severity: Severity) {
        editDraft { it.copy(severity = severity) }
    }

    fun updateNotes(notes: String) {
        if (notes.length > CaptureDraftValidator.MAX_NOTES) return
        editDraft { it.copy(notes = notes) }
    }

    fun dismissError() {
        _state.update { it.copy(formError = null) }
    }

    fun submit(onCreated: (CreatedReport) -> Unit, onQueued: () -> Unit) {
        val draft = _state.value.draft ?: return
        if (_state.value.sending) return
        CaptureDraftValidator.firstError(draft)?.let { error ->
            _state.update { it.copy(formError = error) }
            return
        }
        locationJob?.cancel()
        _state.update { it.copy(sending = true, formError = null, locationLoading = false) }
        viewModelScope.launch {
            draftWrites.withLock {
                drafts.save(draft)
                drafts.updateStatus(draft.clientUuid, DraftStatus.SYNCING)
            }
            when (val outcome = reportRepository.submit(draft)) {
                is SubmitOutcome.Created -> {
                    drafts.updateStatus(
                        draft.clientUuid,
                        DraftStatus.SYNCED,
                        serverReportId = outcome.report.id,
                    )
                    _state.update { it.copy(sending = false, created = outcome.report) }
                    onCreated(outcome.report)
                }
                is SubmitOutcome.Queued -> {
                    drafts.updateStatus(draft.clientUuid, DraftStatus.QUEUED, error = outcome.message)
                    syncTrigger.enqueue()
                    _state.update { it.copy(sending = false, queued = true) }
                    onQueued()
                }
                is SubmitOutcome.NeedsReview -> {
                    drafts.updateStatus(draft.clientUuid, DraftStatus.NEEDS_REVIEW, error = outcome.message)
                    _state.update { it.copy(sending = false, formError = outcome.message) }
                }
                is SubmitOutcome.AuthRequired -> {
                    drafts.updateStatus(
                        draft.clientUuid,
                        DraftStatus.RETRYABLE,
                        error = outcome.message,
                        errorCode = "AUTH_REQUIRED",
                    )
                    _state.update { it.copy(sending = false, formError = outcome.message) }
                }
                is SubmitOutcome.Failed -> {
                    drafts.updateStatus(draft.clientUuid, DraftStatus.PERMANENT_FAILURE, error = outcome.message)
                    _state.update { it.copy(sending = false, formError = outcome.message) }
                }
            }
        }
    }

    private fun editDraft(transform: (ReportDraft) -> ReportDraft) {
        if (_state.value.sending) return
        val draft = _state.value.draft ?: return
        val updated = transform(draft)
        _state.update { it.copy(draft = updated, formError = null) }
        viewModelScope.launch { draftWrites.withLock { drafts.save(updated) } }
    }
}
