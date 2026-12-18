package com.ecosoft.app.ui.municipal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.network.dto.LocationDto
import com.ecosoft.app.core.network.dto.MunicipalDistrict
import com.ecosoft.app.domain.model.ReportCategory
import com.ecosoft.app.domain.repository.CatalogRepository
import com.ecosoft.app.ui.capture.RecyclingPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

@Serializable
internal data class RecyclingPointForm(
    val name: String = "",
    val type: String = "centro_acopio",
    val location: LocationDto? = null,
    val address: String = "",
    val schedule: String = "",
    val acceptedStreams: List<String> = emptyList(),
    val acceptedCategoryIds: List<Int> = emptyList(),
) {
    val isValid: Boolean
        get() = name.trim().length in 3..80 && location != null &&
            (acceptedCategoryIds.isNotEmpty() || acceptedStreams.isNotEmpty())
}

internal interface TerritoryApi {
    @GET("municipal-districts")
    suspend fun districts(): List<MunicipalDistrict>

    @GET("recycling-points")
    suspend fun points(@Query("district") district: String): List<RecyclingPoint>

    @POST("recycling-points")
    suspend fun createPoint(@Body form: RecyclingPointForm): RecyclingPoint

    @PATCH("recycling-points/{id}")
    suspend fun updatePoint(@Path("id") id: String, @Body form: RecyclingPointForm): RecyclingPoint
}

internal data class TerritoryState(
    val districts: List<MunicipalDistrict> = emptyList(),
    val district: MunicipalDistrict? = null,
    val points: List<RecyclingPoint> = emptyList(),
    val categories: List<ReportCategory> = emptyList(),
    val form: RecyclingPointForm? = null,
    val pointId: String? = null,
    val loading: Boolean = true,
    val saving: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
internal class MunicipalTerritoryViewModel @Inject constructor(
    retrofit: Retrofit,
    private val catalog: CatalogRepository,
) : ViewModel() {
    private val api = retrofit.create(TerritoryApi::class.java)
    private val _state = MutableStateFlow(TerritoryState())
    val state = _state.asStateFlow()
    private var loadJob: Job? = null

    init { reload() }

    fun reload(district: MunicipalDistrict? = _state.value.district) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.update { it.copy(district = district, points = emptyList(), loading = true, error = null) }
            try {
                val districts = _state.value.districts.ifEmpty { api.districts() }
                val selected = district ?: districts.firstOrNull { it.code == "150101" } ?: districts.firstOrNull()
                _state.update { it.copy(districts = districts, district = selected) }
                val points = selected?.let { api.points(it.code) }.orEmpty()
                val categories = _state.value.categories.ifEmpty { catalog.load().categories }
                _state.update { it.copy(points = points, categories = categories, loading = false) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                _state.update { it.copy(error = error.toMessage(), loading = false) }
            }
        }
    }

    fun openForm(point: RecyclingPoint? = null) {
        _state.update { state ->
            val form = if (point == null) RecyclingPointForm() else RecyclingPointForm(
                name = point.name,
                type = point.type,
                location = point.location,
                address = point.address.orEmpty(),
                schedule = point.schedule.orEmpty(),
                acceptedStreams = point.acceptedStreams,
                acceptedCategoryIds = point.acceptedCategoryIds,
            )
            state.copy(form = form, pointId = point?.id, error = null)
        }
    }

    fun change(transform: (RecyclingPointForm) -> RecyclingPointForm) {
        _state.update { state -> state.form?.let { state.copy(form = transform(it)) } ?: state }
    }

    fun closeForm() {
        if (!_state.value.saving) _state.update { it.copy(form = null, pointId = null, error = null) }
    }

    fun save() {
        val current = _state.value
        val form = current.form ?: return
        if (current.saving || !form.isValid) return
        _state.update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            try {
                if (current.pointId == null) api.createPoint(form) else api.updatePoint(current.pointId, form)
                _state.update { it.copy(form = null, pointId = null, saving = false) }
                reload()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                _state.update { it.copy(error = error.toMessage(), saving = false) }
            }
        }
    }
}
