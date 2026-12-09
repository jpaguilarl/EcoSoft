package com.ecosoft.app.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.BuildConfig
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.data.location.LocationProvider
import com.ecosoft.app.domain.map.MapCluster
import com.ecosoft.app.domain.map.MapViewport
import com.ecosoft.app.domain.map.ReportClustering
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.domain.repository.ReportsQueryRepository
import com.ecosoft.app.domain.repository.MapReportFilters
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class MapUiState(
    val viewport: MapViewport = MapUiState.defaultViewport(),
    val filters: Set<Priority> = emptySet(),
    val reportFilters: MapReportFilters = MapReportFilters(),
    val clusters: List<MapCluster> = emptyList(),
    val reports: List<ReportSummary> = emptyList(),
    val loading: Boolean = true,
    val error: String? = null,
    val tooMany: Boolean = false,
    val selected: ReportSummary? = null,
    val total: Int = 0,
    val focus: MapFocus? = null,
    val locating: Boolean = false,
    val locationError: String? = null,
    val userPosition: com.ecosoft.app.domain.model.GeoPoint? = null,
) {
    companion object {
        fun defaultViewport(): MapViewport {
            val lat = BuildConfig.DEFAULT_MAP_LAT
            val lng = BuildConfig.DEFAULT_MAP_LNG
            return viewportAround(lat, lng, BuildConfig.DEFAULT_MAP_ZOOM, span = 0.02)
        }

        fun viewportAround(
            latitude: Double,
            longitude: Double,
            zoom: Float,
            span: Double = 0.004,
        ): MapViewport = MapViewport(
            north = latitude + span,
            south = latitude - span,
            east = longitude + span,
            west = longitude - span,
            zoom = zoom,
        )
    }
}

data class MapFocus(val latitude: Double, val longitude: Double, val zoom: Float = 15.5f)

/**
 * Map data (D5-T2): debounced viewport queries, priority filters, in-memory
 * cache per bbox+filter, and grid clustering computed off the render path.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class MapViewModel @Inject constructor(
    private val repository: ReportsQueryRepository,
    focusHolder: com.ecosoft.app.data.map.MapFocusHolder,
    private val locationProvider: LocationProvider,
) : ViewModel() {

    private val _state = MutableStateFlow(MapUiState())

    val state: StateFlow<MapUiState> = _state.asStateFlow()

    private val viewportFlow = MutableStateFlow(_state.value.viewport)
    private val filtersFlow = MutableStateFlow<Set<Priority>>(emptySet())
    private val reportFiltersFlow = MutableStateFlow(MapReportFilters())
    private val cache = mutableMapOf<String, CachedResult>()

    /** A deep-link/report target must not be replaced by automatic centering. */
    private var explicitFocus = false

    private data class CachedResult(
        val reports: List<ReportSummary>,
        val total: Int,
        val tooMany: Boolean,
    )

    init {
        focusHolder.consume()?.let { (lat, lng) ->
            explicitFocus = true
            applyFocus(lat, lng, USER_FOCUS_ZOOM)
        }
        viewModelScope.launch {
            combine(viewportFlow, filtersFlow, reportFiltersFlow, ::Triple)
                .distinctUntilChanged().flatMapLatest { request ->
                    flow {
                        delay(DEBOUNCE_MS)
                        emit(request to load(request.first, request.second, request.third))
                    }
                }.collect { (request, result) ->
                    if (request != Triple(viewportFlow.value, filtersFlow.value, reportFiltersFlow.value)) return@collect
                    when (result) {
                        is LoadResult.Success -> _state.update {
                            it.copy(
                                reports = result.reports,
                                clusters = ReportClustering.cluster(result.reports, it.viewport.zoom),
                                total = result.total,
                                tooMany = result.tooMany,
                                loading = false,
                                error = null,
                            )
                        }

                        is LoadResult.Failure -> _state.update {
                            it.copy(loading = false, error = result.message)
                        }

                        LoadResult.Skipped -> _state.update { it.copy(loading = false) }
                    }
                }
        }
    }

    fun onViewportChanged(viewport: MapViewport) {
        if (!viewport.isValid) return
        val previous = viewportFlow.value
        if (previous.toBbox() == viewport.toBbox() && previous.zoom == viewport.zoom) return
        _state.update { it.copy(viewport = viewport) }
        viewportFlow.value = viewport
    }

    fun togglePriority(priority: Priority) {
        _state.update { current ->
            val next = if (priority in current.filters) {
                current.filters - priority
            } else {
                current.filters + priority
            }
            current.copy(filters = next, selected = null, loading = true)
        }
        filtersFlow.value = _state.value.filters
    }

    fun setPriorityFilter(priority: Priority) {
        val current = _state.value.filters
        val next = if (current == setOf(priority)) emptySet() else setOf(priority)
        if (next == current) return
        _state.update { it.copy(filters = next, selected = null, loading = true, reports = emptyList(), clusters = emptyList()) }
        filtersFlow.value = next
    }

    fun clearFilters() {
        if (_state.value.filters.isEmpty() && _state.value.reportFilters == MapReportFilters()) return
        _state.update { it.copy(filters = emptySet(), reportFilters = MapReportFilters(), selected = null,
            loading = true, reports = emptyList(), clusters = emptyList()) }
        filtersFlow.value = emptySet()
        reportFiltersFlow.value = MapReportFilters()
    }

    fun clearPriority() {
        if (_state.value.filters.isEmpty()) return
        _state.update { it.copy(filters = emptySet(), selected = null, loading = true,
            reports = emptyList(), clusters = emptyList()) }
        filtersFlow.value = emptySet()
    }

    fun applyFilters(filters: MapReportFilters, zone: com.ecosoft.app.domain.model.SensitiveZone?, priorities: Set<Priority> = _state.value.filters) {
        if (_state.value.reportFilters != filters || _state.value.filters != priorities) {
            _state.update { it.copy(reportFilters = filters, filters = priorities, selected = null, loading = true,
                reports = emptyList(), clusters = emptyList()) }
            filtersFlow.value = priorities
            reportFiltersFlow.value = filters
        }
        if (zone != null) {
            explicitFocus = true
            _state.update { it.copy(focus = MapFocus(zone.latitude, zone.longitude, 15f)) }
        }
    }

    fun focusReportLocation(latitude: Double, longitude: Double) {
        explicitFocus = true
        _state.update { it.copy(focus = MapFocus(latitude, longitude, 14f)) }
    }

    fun select(report: ReportSummary?) {
        _state.update { it.copy(selected = report) }
    }

    /**
     * Requests a single location fix and moves the camera to it. Automatic
     * calls (screen opened) never override an explicit report target; a user
     * tap on the location FAB always does.
     */
    fun centerOnUser(fromUser: Boolean) {
        if (!fromUser && explicitFocus) return
        if (_state.value.locating) return
        if (fromUser) explicitFocus = false
        viewModelScope.launch {
            _state.update { it.copy(locating = true, locationError = null) }
            val point = withTimeoutOrNull(LOCATION_TIMEOUT_MS) {
                runCatching { locationProvider.current() }.getOrNull()
            }
            if (point == null || !point.isUsable) {
                _state.update {
                    it.copy(
                        locating = false,
                        locationError = if (fromUser) LOCATION_ERROR else it.locationError,
                    )
                }
                return@launch
            }
            if (!fromUser && explicitFocus) {
                _state.update { it.copy(locating = false, userPosition = point) }
                return@launch
            }
            _state.update {
                it.copy(
                    locating = false,
                    locationError = null,
                    userPosition = point,
                    focus = MapFocus(point.latitude, point.longitude, USER_FOCUS_ZOOM),
                    viewport = MapUiState.viewportAround(
                        point.latitude,
                        point.longitude,
                        USER_FOCUS_ZOOM,
                    ),
                )
            }
            viewportFlow.value = _state.value.viewport
        }
    }

    /** The map host has applied [MapUiState.focus]; clear the one-shot target. */
    fun consumeFocus() {
        _state.update { it.copy(focus = null) }
    }

    fun dismissLocationError() {
        _state.update { it.copy(locationError = null) }
    }

    fun retry() {
        viewportFlow.value = viewportFlow.value
        _state.update { it.copy(loading = true, error = null) }
        reloadNow()
    }

    private fun applyFocus(latitude: Double, longitude: Double, zoom: Float) {
        val focused = MapUiState.viewportAround(latitude, longitude, zoom)
        _state.value = _state.value.copy(viewport = focused)
        viewportFlow.value = focused
    }

    private fun reloadNow() {
        val viewport = _state.value.viewport
        val filters = _state.value.filters
        val reportFilters = _state.value.reportFilters
        cache.remove(cacheKey(viewport, filters, reportFilters))
        viewModelScope.launch {
            val result = load(viewport, filters, reportFilters, useCache = false)
            if (_state.value.viewport != viewport || _state.value.filters != filters || _state.value.reportFilters != reportFilters) return@launch
            when (result) {
                is LoadResult.Success -> _state.update {
                    it.copy(
                        reports = result.reports,
                        clusters = ReportClustering.cluster(result.reports, it.viewport.zoom),
                        total = result.total,
                        tooMany = result.tooMany,
                        loading = false,
                        error = null,
                    )
                }

                is LoadResult.Failure -> _state.update { it.copy(loading = false, error = result.message) }
                LoadResult.Skipped -> _state.update { it.copy(loading = false) }
            }
        }
    }

    private sealed interface LoadResult {
        data class Success(
            val reports: List<ReportSummary>,
            val total: Int,
            val tooMany: Boolean,
        ) : LoadResult

        data class Failure(val message: String) : LoadResult
        data object Skipped : LoadResult
    }

    private suspend fun load(
        viewport: MapViewport,
        filters: Set<Priority>,
        reportFilters: MapReportFilters,
        useCache: Boolean = true,
    ): LoadResult {
        val bbox = viewport.toBbox() ?: return LoadResult.Skipped
        val key = cacheKey(viewport, filters, reportFilters)
        if (useCache) {
            cache[key]?.let { cached ->
                return LoadResult.Success(cached.reports, cached.total, cached.tooMany)
            }
        }
        _state.update { it.copy(loading = true, error = null) }
        return try {
            val result = repository.mapReports(bbox, filters, MAP_PAGE_SIZE, reportFilters)
            cache[key] = CachedResult(result.reports, result.total, result.tooMany)
            // Keep the cache bounded for long sessions.
            if (cache.size > MAX_CACHE_ENTRIES) cache.remove(cache.keys.first())
            LoadResult.Success(result.reports, result.total, result.tooMany)
        } catch (error: DomainError) {
            val message = when (error) {
                is DomainError.Network, is DomainError.Timeout -> "Sin conexión. No pudimos cargar el mapa."

                is DomainError.Api -> error.detail ?: "No pudimos cargar el mapa"
                else -> "No pudimos cargar el mapa"
            }
            LoadResult.Failure(message)
        }
    }

    private fun cacheKey(viewport: MapViewport, filters: Set<Priority>, reportFilters: MapReportFilters): String =
        "${viewport.toBbox()}|${filters.map { it.name }.sorted().joinToString(",")}|$reportFilters"

    private companion object {
        const val DEBOUNCE_MS = 400L
        const val MAP_PAGE_SIZE = 500
        const val MAX_CACHE_ENTRIES = 24
        const val USER_FOCUS_ZOOM = 15.5f
        const val LOCATION_TIMEOUT_MS = 15_000L
        const val LOCATION_ERROR = "No pudimos obtener tu ubicación. Inténtalo de nuevo."
    }
}
