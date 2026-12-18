package com.ecosoft.app.ui.zones

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.domain.map.MapViewport
import com.ecosoft.app.domain.model.SensitiveZone
import com.ecosoft.app.domain.repository.MunicipalRepository
import com.ecosoft.app.ui.municipal.toMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ZoneForm(
    val id: String? = null,
    val name: String = "",
    val type: String = SensitiveZone.TYPE_SCHOOL,
    val latitude: Double,
    val longitude: Double,
    val radiusM: Int = 80,
    val imported: Boolean = false,
) {
    val isNew: Boolean get() = id == null
    val isValid: Boolean get() = name.trim().length in 3..80 && radiusM in 20..500
}

data class ZonesUiState(
    val zones: List<SensitiveZone> = emptyList(),
    val form: ZoneForm? = null,
    val loading: Boolean = true,
    val saving: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val confirmDeactivate: SensitiveZone? = null,
)

/** Sensitive-zone management (D7-T5). */
@HiltViewModel
class ZonesViewModel @Inject constructor(
    private val repository: MunicipalRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(ZonesUiState())
    val state: StateFlow<ZonesUiState> = _state.asStateFlow()

    private var bounds: String? = null
    private var loadJob: Job? = null

    fun updateViewport(viewport: MapViewport) {
        val area = viewport.toBbox() ?: return
        if (area == bounds) return
        bounds = area
        load(waitForMap = true)
    }

    fun load(waitForMap: Boolean = false) {
        val area = bounds ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (waitForMap) delay(275)
            _state.update { it.copy(loading = true, error = null) }
            try {
                val zones = repository.zonesIn(area)
                _state.update { it.copy(zones = zones, loading = false) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(loading = false, error = error.toMessage()) }
            }
        }
    }

    fun startCreate(latitude: Double, longitude: Double) {
        _state.update {
            it.copy(
                form = ZoneForm(latitude = latitude, longitude = longitude),
                message = null,
            )
        }
    }

    fun startEdit(zone: SensitiveZone) {
        _state.update {
            it.copy(
                form = ZoneForm(
                    id = zone.id,
                    name = zone.name,
                    type = zone.type,
                    latitude = zone.latitude,
                    longitude = zone.longitude,
                    radiusM = zone.radiusM,
                    imported = zone.footprint.isNotEmpty(),
                ),
            )
        }
    }

    fun updateForm(transform: (ZoneForm) -> ZoneForm) {
        _state.update { state -> state.form?.let { state.copy(form = transform(it)) } ?: state }
    }

    fun dismissForm() {
        _state.update { it.copy(form = null) }
    }

    fun save() {
        val form = _state.value.form ?: return
        if (!form.isValid || _state.value.saving) return
        _state.update { it.copy(saving = true) }
        viewModelScope.launch {
            val result = runCatching {
                if (form.isNew) {
                    repository.createZone(
                        name = form.name.trim(),
                        type = form.type,
                        latitude = form.latitude,
                        longitude = form.longitude,
                        radiusM = form.radiusM,
                    )
                } else {
                    repository.updateZone(
                        zoneId = form.id!!,
                        name = form.name.trim(),
                        type = form.type,
                        latitude = form.latitude,
                        longitude = form.longitude,
                        radiusM = form.radiusM,
                    )
                }
            }
            result.onSuccess { mutation ->
                val action = if (form.isNew) "Zona creada" else "Zona actualizada"
                val message = mutation.estimatedReports?.let { count ->
                    "$action. Actualizando prioridades de $count reportes."
                } ?: action
                _state.update {
                    it.copy(form = null, saving = false, message = message)
                }
                load()
            }.onFailure { error ->
                _state.update { it.copy(saving = false, message = error.toMessage()) }
            }
        }
    }

    fun askDeactivate(zone: SensitiveZone) {
        _state.update { it.copy(confirmDeactivate = zone, form = null) }
    }

    fun dismissDeactivate() {
        _state.update { it.copy(confirmDeactivate = null) }
    }

    fun deactivate() {
        val zone = _state.value.confirmDeactivate ?: return
        _state.update { it.copy(confirmDeactivate = null, saving = true) }
        viewModelScope.launch {
            runCatching { repository.deactivateZone(zone.id) }
                .onSuccess { mutation ->
                    val message = mutation.estimatedReports?.let { count ->
                        "Zona desactivada. Actualizando prioridades de $count reportes."
                    } ?: "Zona desactivada."
                    _state.update { it.copy(saving = false, message = message) }
                    load()
                }
                .onFailure { error ->
                    _state.update { it.copy(saving = false, message = error.toMessage()) }
                }
        }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }
}
