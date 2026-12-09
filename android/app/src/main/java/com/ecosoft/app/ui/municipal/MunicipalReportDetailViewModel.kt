package com.ecosoft.app.ui.municipal

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.domain.model.ReportDetail
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.domain.repository.MunicipalRepository
import com.ecosoft.app.domain.repository.ReportsQueryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MunicipalDetailUiState(
    val detail: ReportDetail? = null,
    val loading: Boolean = true,
    val error: String? = null,
    val actionInProgress: Boolean = false,
    val conflict: Boolean = false,
    val message: String? = null,
)

/** Municipal report detail plus audited status changes (D7-T4). */
@HiltViewModel
class MunicipalReportDetailViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val reports: ReportsQueryRepository,
    private val municipal: MunicipalRepository,
) : ViewModel() {

    private val reportId: String = savedState.get<String>("reportId").orEmpty()

    private val _state = MutableStateFlow(MunicipalDetailUiState())
    val state: StateFlow<MunicipalDetailUiState> = _state.asStateFlow()

    init {
        load()
    }

    fun load() {
        _state.update { it.copy(loading = true, error = null, conflict = false) }
        viewModelScope.launch {
            runCatching { reports.detail(reportId) }
                .onSuccess { detail ->
                    _state.update { it.copy(detail = detail, loading = false, error = null) }
                }
                .onFailure { error ->
                    _state.update {
                        it.copy(
                            loading = false,
                            error = if (error is DomainError.Api && error.code == "REPORT_NOT_FOUND") {
                                "Este reporte ya no está disponible"
                            } else {
                                "\u0021No pudimos cargar el reporte!"
                            },
                        )
                    }
                }
        }
    }

    fun changeStatus(target: ReportStatus, note: String?) {
        val detail = _state.value.detail ?: return
        if (_state.value.actionInProgress) return
        _state.update { it.copy(actionInProgress = true, conflict = false, message = null) }
        viewModelScope.launch {
            runCatching {
                municipal.changeStatus(
                    reportId = detail.id,
                    status = target,
                    expectedStatus = detail.status,
                    note = note,
                )
            }.onSuccess { updated ->
                _state.update {
                    it.copy(
                        detail = updated,
                        actionInProgress = false,
                        message = "Estado actualizado a ${updated.status.label}.",
                    )
                }
            }.onFailure { error ->
                val api = error as? DomainError.Api
                _state.update {
                    it.copy(
                        actionInProgress = false,
                        conflict = api?.code == "STATUS_CONFLICT",
                        message = when (api?.code) {
                            "STATUS_CONFLICT" ->
                                "Alguien más actualizó este reporte. Vuelve a cargarlo para continuar."
                            "INVALID_TRANSITION" ->
                                api.detail ?: "Ese cambio de estado no está permitido."
                            else -> error.toMessage()
                        },
                    )
                }
                if (api?.code == "STATUS_CONFLICT") load()
            }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    companion object {
        fun transitions(status: ReportStatus): List<StatusAction> = when (status) {
            ReportStatus.PENDING -> listOf(
                StatusAction(
                    label = "Iniciar atención",
                    target = ReportStatus.IN_ATTENTION,
                    requiresNote = false,
                    primary = true,
                ),
            )
            ReportStatus.IN_ATTENTION -> listOf(
                StatusAction(
                    label = "Finalizar reporte",
                    target = ReportStatus.RESOLVED,
                    requiresNote = true,
                    primary = true,
                ),
                StatusAction(
                    label = "Devolver a pendiente",
                    target = ReportStatus.PENDING,
                    requiresNote = true,
                    primary = false,
                ),
            )
            ReportStatus.RESOLVED -> listOf(
                StatusAction(
                    label = "Reabrir",
                    target = ReportStatus.IN_ATTENTION,
                    requiresNote = true,
                    primary = false,
                ),
            )
        }
    }
}

data class StatusAction(
    val label: String,
    val target: ReportStatus,
    val requiresNote: Boolean,
    val primary: Boolean,
)
