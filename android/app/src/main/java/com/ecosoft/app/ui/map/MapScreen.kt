package com.ecosoft.app.ui.map

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ecosoft.app.core.designsystem.component.EcoFab
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoSecondaryButton
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.PriorityChip
import com.ecosoft.app.core.designsystem.component.StatusChip
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.ui.common.EcoAsyncImage
import com.ecosoft.app.domain.map.MAX_MAP_ZOOM
import com.ecosoft.app.domain.map.MapViewport
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.domain.repository.MapReportFilters
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.ui.common.EcoShell
import com.ecosoft.app.ui.home.formatRelative
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

/**
 * Mapa (D5-T1..T4): OpenStreetMap tiles via osmdroid with priority markers,
 * grid clusters, filters, legend and preview sheet. No API key required.
 */
@Composable
fun MapScreen(
    municipal: Boolean,
    selectedRoute: String?,
    destinations: List<com.ecosoft.app.core.designsystem.component.EcoBottomDestination>,
    onSelect: (String) -> Unit,
    onOpenReport: (String) -> Unit,
    onStartCapture: () -> Unit,
    onOpenZones: (() -> Unit)? = null,
    viewModel: MapViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    EcoShell(
        title = if (municipal) "Mapa municipal" else "Mapa",
        destinations = destinations,
        selectedRoute = selectedRoute,
        onSelect = onSelect,
        showBrand = !municipal,
        actions = {
            if (municipal && onOpenZones != null) {
                com.ecosoft.app.core.designsystem.component.EcoTextAction(
                    text = "Zonas",
                    onClick = onOpenZones,
                )
            }
        },
    ) {
        MapCanvas(state = state, viewModel = viewModel, onStartCapture = onStartCapture, citizen = !municipal)
        if (state.selected != null) {
            ReportPreviewSheet(
                report = state.selected!!,
                onDismiss = { viewModel.select(null) },
                onOpenReport = { reportId ->
                    viewModel.select(null)
                    onOpenReport(reportId)
                },
            )
        }
    }
}

@Composable
private fun MapCanvas(
    state: MapUiState,
    viewModel: MapViewModel,
    onStartCapture: () -> Unit,
    citizen: Boolean,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var hasLocationPermission by remember { mutableStateOf(hasLocationAccess(context)) }
    var permissionRequested by rememberSaveable { mutableStateOf(false) }
    // Deliberately not saveable: re-entering the map (or rotating) should
    // center on the user again; the permission prompt itself is saveable.
    var autoCenterRequested by remember { mutableStateOf(false) }
    var permissionBannerDismissed by rememberSaveable { mutableStateOf(false) }

    fun centerAutomatically() {
        if (autoCenterRequested) return
        autoCenterRequested = true
        viewModel.centerOnUser(fromUser = false)
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        val granted = grants.values.any { it }
        hasLocationPermission = granted
        if (granted) {
            permissionBannerDismissed = false
            centerAutomatically()
        }
    }

    fun requestLocationPermission() {
        permissionRequested = true
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            ),
        )
    }

    // Center on the user the first time the screen opens (or as soon as the
    // permission dialog is accepted). Denials fall through to the banner.
    LaunchedEffect(Unit) {
        if (hasLocationPermission) {
            centerAutomatically()
        } else if (!permissionRequested) {
            requestLocationPermission()
        }
    }

    // Re-check after returning from the system settings screen.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        hasLocationPermission = hasLocationAccess(context)
        if (hasLocationPermission) centerAutomatically()
    }

    val permanentlyDenied = !hasLocationPermission && permissionRequested &&
        (activity == null ||
            !ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ))

    val priorityHigh = EcoTheme.colors.priorityHigh.toArgb()
    val priorityMedium = EcoTheme.colors.priorityMedium.toArgb()
    val priorityLow = EcoTheme.colors.priorityLow.toArgb()
    val clusterColor = MaterialTheme.colorScheme.primaryContainer.toArgb()
    val labelColor = MaterialTheme.colorScheme.onPrimaryContainer.toArgb()

    val overlay = remember { ReportsOverlay() }
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var exampleId by rememberSaveable { mutableStateOf<Int?>(null) }
    var fullExample by rememberSaveable { mutableStateOf(false) }
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    val currentPosition = if (hasLocationPermission) state.userPosition else null
    val samples = if (citizen) mapExamples.filter { it.matches(state.filters, state.reportFilters) } else emptyList()
    val visibleSampleCount = samples.count {
        it.latitude in state.viewport.south..state.viewport.north &&
            it.longitude in state.viewport.west..state.viewport.east
    }

    androidx.compose.runtime.DisposableEffect(
        mapView, samples, currentPosition, priorityHigh, priorityMedium, priorityLow,
    ) {
        val map = mapView
        val added = mutableListOf<Marker>()
        if (map != null) {
            fun marker(point: GeoPoint, color: Int, caption: String, action: (() -> Unit)? = null) {
                val bitmap = MapMarkerPainter.dot(context, color)
                val drawable = BitmapDrawable(context.resources, bitmap).apply {
                    setBounds(0, 0, bitmap.width, bitmap.height)
                }
                added.add(Marker(map).apply {
                    position = point
                    title = caption
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    icon = drawable
                    if (action != null) setOnMarkerClickListener { _, _ ->
                        action()
                        true
                    }
                })
            }
            val colors = mapOf(Priority.HIGH to priorityHigh, Priority.MEDIUM to priorityMedium, Priority.LOW to priorityLow)
            samples.forEach { item ->
                marker(GeoPoint(item.latitude, item.longitude), colors.getValue(item.priority), item.name) {
                    viewModel.select(null)
                    fullExample = false
                    exampleId = item.number
                }
            }
            currentPosition?.let {
                marker(GeoPoint(it.latitude, it.longitude), Color(0xFF205AC8).toArgb(), "Tu ubicación")
            }
            map.overlays.addAll(added)
            map.invalidate()
        }
        onDispose {
            map?.overlays?.removeAll(added.toSet())
            map?.invalidate()
        }
    }

    LaunchedEffect(mapView) {
        val map = mapView ?: return@LaunchedEffect
        if (!map.overlays.contains(overlay)) map.overlays.add(overlay)
        map.invalidate()
    }
    LaunchedEffect(overlay, viewModel) {
        overlay.onClusterClick = { cluster, map ->
            if (cluster.isCluster) {
                map.controller.animateTo(GeoPoint(cluster.latitude, cluster.longitude))
                map.controller.setZoom(
                    (map.zoomLevelDouble + 2).coerceAtMost(MAX_MAP_ZOOM.toDouble()),
                )
            } else {
                exampleId = null
                viewModel.select(cluster.reports.first())
            }
        }
    }
    LaunchedEffect(state.focus, mapView) {
        val focus = state.focus ?: return@LaunchedEffect
        val map = mapView ?: return@LaunchedEffect
        map.controller.setZoom(focus.zoom.toDouble())
        map.controller.animateTo(GeoPoint(focus.latitude, focus.longitude))
        viewModel.consumeFocus()
    }
    LaunchedEffect(
        state.clusters,
        priorityHigh,
        priorityMedium,
        priorityLow,
        clusterColor,
        labelColor,
    ) {
        overlay.bitmapFor = { cluster ->
            MapMarkerPainter.bitmapFor(
                context = context,
                cluster = cluster,
                highColor = priorityHigh,
                mediumColor = priorityMedium,
                lowColor = priorityLow,
                clusterColor = clusterColor,
                clusterTextColor = labelColor,
            )
        }
        overlay.clusters = state.clusters
        mapView?.invalidate()
    }

    Column(Modifier.fillMaxSize()) {
        MapControls(
            selected = state.filters,
            onClear = viewModel::clearPriority,
            onFilter = viewModel::setPriorityFilter,
            hasExtraFilters = state.reportFilters != MapReportFilters(),
            onOpenFilters = { filtersOpen = true },
        )
        Box(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f)
            .clipToBounds()
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) {
        EcoMapView(
            initialViewport = state.viewport,
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = "Mapa con ${state.reports.size + visibleSampleCount} reportes en esta área"
                },
            onViewportChanged = viewModel::onViewportChanged,
            onMapReady = { mapView = it },
        )

        Text(
            text = "© OpenStreetMap contributors",
            style = EcoType.caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = EcoSpacing.page, bottom = EcoSpacing.page)
                .background(
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    EcoShape.sm,
                )
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(horizontal = EcoSpacing.page)
                .padding(top = EcoSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
        ) {
            if (!hasLocationPermission && !permissionBannerDismissed) {
                MapLocationBanner(
                    message = if (permanentlyDenied) {
                        "Activa la ubicación en los ajustes del sistema para centrar el mapa."
                    } else {
                        "Permite la ubicación para centrar el mapa en tu posición."
                    },
                    actionLabel = if (permanentlyDenied) "Ajustes" else "Permitir",
                    onAction = {
                        if (permanentlyDenied) {
                            openAppSettings(context)
                        } else {
                            requestLocationPermission()
                        }
                    },
                    onDismiss = { permissionBannerDismissed = true },
                )
            }
            state.locationError?.let { error ->
                MapLocationBanner(
                    message = error,
                    actionLabel = "Reintentar",
                    onAction = {
                        if (hasLocationPermission) {
                            viewModel.centerOnUser(fromUser = true)
                        } else {
                            requestLocationPermission()
                        }
                    },
                    onDismiss = viewModel::dismissLocationError,
                )
            }
        }

        if (state.tooMany) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 88.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = EcoShape.md,
            ) {
                Text(
                    text = "Acerca el mapa para ver todos los reportes",
                    style = EcoType.bodySm,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = EcoSpacing.md, vertical = EcoSpacing.sm),
                )
            }
        }

        state.error?.let { error ->
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 104.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                shape = EcoShape.md,
            ) {
                Row(
                    modifier = Modifier.padding(EcoSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = error,
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Spacer(Modifier.width(EcoSpacing.sm))
                    EcoTextAction(
                        text = "Reintentar",
                        onClick = viewModel::retry,
                    )
                }
            }
        }

        if (visibleSampleCount == 0 && state.clusters.isEmpty() && !state.loading && state.error == null) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 104.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = EcoShape.md,
            ) {
                Column(Modifier.padding(horizontal = EcoSpacing.md, vertical = EcoSpacing.sm)) {
                    Text(
                        text = if (state.filters.isEmpty() && state.reportFilters == MapReportFilters()) {
                            "No hay reportes en esta zona."
                        } else "No hay reportes que coincidan con estos filtros.",
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (samples.isNotEmpty()) {
                        TextButton(onClick = {
                            viewModel.focusReportLocation(
                                samples.map { it.latitude }.average(),
                                samples.map { it.longitude }.average(),
                            )
                        }) { Text("Centrar en Lima") }
                    }
                }
            }
        }

        if (visibleSampleCount == 0 && state.loading && state.clusters.isEmpty()) {
            Surface(
                modifier = Modifier.align(Alignment.Center),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = EcoShape.md,
            ) {
                Row(
                    Modifier.padding(EcoSpacing.md),
                    horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Cargando reportes", style = EcoType.bodySm)
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(EcoSpacing.page),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
        ) {
            if (state.locating) {
                Surface(
                    shape = EcoShape.lg,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(56.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp,
                        )
                    }
                }
            } else {
                EcoFab(
                    onClick = {
                        if (hasLocationPermission) {
                            viewModel.centerOnUser(fromUser = true)
                        } else {
                            requestLocationPermission()
                        }
                    },
                    contentDescription = "Centrar en mi ubicación",
                    icon = EcoIcons.MyLocation,
                )
            }
            if (citizen) EcoFab(
                onClick = onStartCapture,
                contentDescription = "Reportar punto",
                icon = EcoIcons.Add,
            )
        }
        }
    }
    if (filtersOpen) {
        MapFilterDialog(state.reportFilters, state.filters, { filtersOpen = false }, onApply = { filters, zone, priorities ->
            viewModel.applyFilters(filters, zone, priorities)
            filtersOpen = false
        })
    }
    samples.firstOrNull { it.number == exampleId }?.let { example ->
        val close = { exampleId = null }
        if (fullExample) MapExampleDetail(example, close) { latitude, longitude ->
            close()
            viewModel.focusReportLocation(latitude, longitude)
        } else MapExamplePreview(example, close) { fullExample = true }
    }
}

@Composable
private fun MapControls(
    selected: Set<Priority>,
    onClear: () -> Unit,
    onFilter: (Priority) -> Unit,
    hasExtraFilters: Boolean,
    onOpenFilters: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = EcoSpacing.page, vertical = EcoSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
    ) {
        Surface(Modifier.fillMaxWidth(), shape = EcoShape.lg, color = scheme.surface,
            border = BorderStroke(1.dp, scheme.outlineVariant)) {
            Column(Modifier.padding(horizontal = EcoSpacing.sm, vertical = EcoSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    FilterHeading("Prioridad")
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onOpenFilters,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)) {
                        Text(if (hasExtraFilters) "Más filtros · activos" else "Más filtros", style = EcoType.labelLg)
                        Icon(EcoIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(17.dp))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
                    MapFilterOption("Todas", selected.isEmpty(), onClear, modifier = Modifier.weight(1f))
                    Priority.entries.forEach { priority ->
                        MapFilterOption(priority.label, selected == setOf(priority), { onFilter(priority) },
                            modifier = Modifier.weight(1f), color = priorityColor(priority))
                    }
                }
                PriorityLegend()
            }
        }
    }
}

@Composable
private fun FilterHeading(title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.width(3.dp).height(22.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Text(title, style = EcoType.titleMd)
    }
}

@Composable
private fun priorityColor(priority: Priority): Color = when (priority) {
    Priority.HIGH -> EcoTheme.colors.priorityHigh
    Priority.MEDIUM -> EcoTheme.colors.priorityMedium
    Priority.LOW -> EcoTheme.colors.priorityLow
}

@Composable
private fun PriorityLegend() {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Priority.entries.forEachIndexed { index, priority ->
            if (index > 0) VerticalDivider(Modifier.height(32.dp), color = MaterialTheme.colorScheme.outlineVariant)
            val meaning = when (priority) {
                Priority.HIGH -> "Atención urgente"
                Priority.MEDIUM -> "Atención moderada"
                Priority.LOW -> "Prioridad baja"
            }
            Row(Modifier.weight(1f).padding(horizontal = 5.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.padding(top = 4.dp).size(8.dp).background(priorityColor(priority), CircleShape))
                Column {
                    Text(priority.label, style = EcoType.labelLg)
                    Text(meaning, style = EcoType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun MapFilterOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color? = null,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.heightIn(min = 42.dp).selectable(selected, onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (selected) scheme.primaryContainer else scheme.surfaceContainer,
        contentColor = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
        border = if (selected) BorderStroke(1.dp, scheme.primary) else null,
    ) {
        Row(Modifier.padding(horizontal = 7.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            if (color != null) Box(Modifier.size(9.dp).background(color, CircleShape))
            Text(label, style = if (selected) EcoType.labelLg else EcoType.bodySm)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapFilterDialog(
    initial: MapReportFilters,
    initialPriorities: Set<Priority>,
    onDismiss: () -> Unit,
    onApply: (MapReportFilters, com.ecosoft.app.domain.model.SensitiveZone?, Set<Priority>) -> Unit,
    zonesViewModel: com.ecosoft.app.ui.zones.ZonesViewModel = hiltViewModel(),
) {
    val zones by zonesViewModel.state.collectAsStateWithLifecycle()
    var filters by remember { mutableStateOf(initial) }
    var priority by rememberSaveable { mutableStateOf(initialPriorities.singleOrNull()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Más filtros", style = EcoType.headlineMd) },
        text = {
            Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(EcoSpacing.md)) {
                FilterGroup("Prioridad") {
                    MapFilterOption("Todas", priority == null, { priority = null })
                    Priority.entries.forEach { value ->
                        MapFilterOption(value.label, priority == value, { priority = value }, color = priorityColor(value))
                    }
                }
                FilterGroup("Estado") {
                    (listOf(null) + ReportStatus.entries).forEach { status ->
                        MapFilterOption(status?.label ?: "Todos", filters.status == status, { filters = filters.copy(status = status) })
                    }
                }
                FilterGroup("Fecha") {
                    listOf(null, 7L, 30L, 90L).forEach { days ->
                        MapFilterOption(days?.let { "Últimos $it días" } ?: "Cualquier fecha", filters.days == days,
                            { filters = filters.copy(days = days) })
                    }
                }
                FilterGroup("Zona sensible") {
                    MapFilterOption("Cualquier zona", filters.zoneId == null, { filters = filters.copy(zoneId = null) })
                    zones.zones.filter { it.isActive }.forEach { zone ->
                        MapFilterOption(zone.name, filters.zoneId == zone.id, { filters = filters.copy(zoneId = zone.id) })
                    }
                }
                if (zones.loading) Text("Cargando zonas…", style = EcoType.bodySm)
                if (zones.error != null) EcoTextAction("Volver a cargar zonas", zonesViewModel::load)
            }
        },
        confirmButton = {
            EcoPrimaryButton("Aplicar", {
                onApply(filters, zones.zones.find { it.id == filters.zoneId }, setOfNotNull(priority))
            })
        },
        dismissButton = {
            EcoTextAction("Limpiar", {
                filters = MapReportFilters()
                priority = null
            })
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterGroup(title: String, options: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
        FilterHeading(title)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
            options()
        }
    }
}

@Composable
private fun MapLocationBanner(
    message: String,
    actionLabel: String?,
    onAction: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = EcoShape.md,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = EcoSpacing.md, vertical = EcoSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = EcoType.bodySm,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.width(EcoSpacing.sm))
                EcoTextAction(text = actionLabel, onClick = onAction)
            }
            EcoTextAction(text = "Cerrar", onClick = onDismiss)
        }
    }
}

private fun hasLocationAccess(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun openAppSettings(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReportPreviewSheet(
    report: ReportSummary,
    onDismiss: () -> Unit,
    onOpenReport: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = EcoSpacing.page)
                .padding(bottom = EcoSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.size(72.dp),
                ) {
                    if (report.thumbUrl != null) {
                        EcoAsyncImage(
                            model = report.thumbUrl,
                            contentDescription = "Foto del reporte de ${report.category.name}",
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(EcoIcons.Photo, contentDescription = null)
                        }
                    }
                }
                Spacer(Modifier.width(EcoSpacing.md))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = report.category.name,
                        style = EcoType.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${formatRelative(report.capturedAtEpochMs)} · ${report.status.label}",
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(EcoSpacing.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
                        PriorityChip(report.priority)
                        StatusChip(report.status)
                    }
                }
            }
            if (report.activeCount > 1) {
                Text(
                    text = "${report.activeCount} reportes activos en este punto",
                    style = EcoType.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            EcoPrimaryButton(
                text = "Ver detalle",
                onClick = { onOpenReport(report.id) },
                fullWidth = true,
            )
        }
    }
}

private fun priorityLabel(priority: Priority): String = "Prioridad ${priority.label.lowercase()}"
