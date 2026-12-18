package com.ecosoft.app.ui.municipal

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoEmptyState
import com.ecosoft.app.core.designsystem.component.EcoErrorState
import com.ecosoft.app.core.designsystem.component.EcoLoading
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.FilterPill
import com.ecosoft.app.core.designsystem.component.PriorityChip
import com.ecosoft.app.core.designsystem.component.StatusChip
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.ui.common.EcoAsyncImage
import com.ecosoft.app.ui.common.EcoShell
import com.ecosoft.app.ui.common.MunicipalDestinations
import com.ecosoft.app.ui.home.formatRelative
import com.ecosoft.app.ui.map.priorityColor
import kotlin.math.roundToInt

/** Municipal prioritized inbox (D7-T2). */
@Composable
fun MunicipalInboxScreen(
    selectedRoute: String?,
    onSelect: (String) -> Unit,
    onOpenReport: (String) -> Unit,
    viewModel: MunicipalInboxViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var filtersOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshOnResume() }
    LaunchedEffect(state.filters) { listState.scrollToItem(0) }

    LaunchedEffect(listState, state.items.size, state.loading, state.endReached) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
            .collect { last ->
                if (last >= state.items.size - 3) viewModel.loadMore()
            }
    }

    EcoShell(
        title = "Inicio municipal",
        destinations = MunicipalDestinations,
        selectedRoute = selectedRoute,
        onSelect = onSelect,
        actions = {
            EcoTextAction(
                text = if (state.filters.activeCount == 0) {
                    "Filtros"
                } else {
                    "Filtros (${state.filters.activeCount})"
                },
                onClick = { filtersOpen = true },
            )
        },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            EcoCard(
                modifier = Modifier.padding(horizontal = EcoSpacing.page, vertical = EcoSpacing.xs).fillMaxWidth(),
            ) {
                val total = if (state.total == 1) "1 reporte" else "${state.total} reportes"
                Text(
                    text = if (state.loading) "Actualizando reportes…" else total,
                    style = EcoType.headlineLg,
                )
                val recent = state.filters.fromEpochMs == null && state.filters.toEpochMs == null
                Text(
                    text = if (recent) "Últimos 90 días · Mayor prioridad primero" else "Mayor prioridad primero",
                    style = EcoType.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.municipality?.let { name ->
                    Text(name, style = EcoType.labelLg, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                state.zones.firstOrNull { state.municipality == null && it.isSanMarcosPilot }?.let { zone ->
                    val pilotSelected = state.filters.zoneId == zone.id
                    Text(
                        text = "Bandeja municipal · Lima y Callao",
                        style = EcoType.labelLg,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FilterPill(
                        label = if (pilotSelected) "Entorno de San Marcos seleccionado" else "Filtrar por entorno de San Marcos",
                        selected = pilotSelected,
                        onClick = { viewModel.applyFilters(state.filters.copy(zoneId = if (pilotSelected) null else zone.id)) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    .padding(horizontal = EcoSpacing.page),
                horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
            ) {
                val active = setOf(ReportStatus.PENDING, ReportStatus.IN_ATTENTION)
                val choices = listOf("Activos" to active, "Todos" to ReportStatus.entries.toSet()) +
                    ReportStatus.entries.map { it.label to setOf(it) }
                choices.forEach { (label, statuses) ->
                    FilterPill(label, state.filters.statuses == statuses, {
                        viewModel.applyFilters(state.filters.copy(statuses = statuses))
                    })
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = EcoSpacing.page),
                horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
            ) {
                FilterPill("Toda prioridad", state.filters.priorities.isEmpty(), {
                    viewModel.applyFilters(state.filters.copy(priorities = emptySet()))
                })
                Priority.entries.forEach { priority ->
                    val color = priorityColor(priority)
                    FilterPill(priority.label, priority in state.filters.priorities, {
                        viewModel.togglePriority(priority)
                    }, indicatorColor = color)
                }
            }

            when {
                state.loading -> EcoLoading(
                    modifier = Modifier.padding(EcoSpacing.page),
                    rows = 4,
                )
                state.error != null -> EcoErrorState(
                    message = state.error!!,
                    onRetry = viewModel::refresh,
                    modifier = Modifier.padding(EcoSpacing.page),
                )
                state.items.isEmpty() -> EcoEmptyState(
                    icon = EcoIcons.Home,
                    title = if (state.filters.activeCount > 0) "No hay reportes con estos filtros"
                        else "No hay reportes activos",
                    body = if (state.filters.activeCount > 0) "Prueba con otros filtros."
                        else "Usa Todos para ver también los reportes resueltos.",
                    ctaLabel = if (state.filters.activeCount > 0) "Limpiar filtros" else "Ver todos los estados",
                    onCta = {
                        if (state.filters.activeCount > 0) viewModel.clearFilters()
                        else viewModel.applyFilters(state.filters.copy(statuses = ReportStatus.entries.toSet()))
                    },
                    modifier = Modifier.padding(top = EcoSpacing.lg),
                )
                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = EcoSpacing.page,
                        end = EcoSpacing.page,
                        top = EcoSpacing.sm,
                        bottom = EcoSpacing.xl,
                    ),
                    verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
                ) {
                    items(state.items, key = { it.id }) { report ->
                        PrioritizedCard(report = report, onClick = { onOpenReport(report.id) })
                    }
                    if (state.loadingMore) {
                        item(key = "loading-more") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(EcoSpacing.md),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            }
                        }
                    }
                }
            }
        }
    }

    if (filtersOpen) {
        InboxFiltersSheet(
            filters = state.filters,
            categories = state.categories,
            zones = state.zones,
            onDismiss = { filtersOpen = false },
            onApply = { filters ->
                filtersOpen = false
                viewModel.applyFilters(filters)
            },
            onClear = {
                filtersOpen = false
                viewModel.clearFilters()
            },
        )
    }
}

@Composable
private fun PrioritizedCard(report: ReportSummary, onClick: () -> Unit) {
    EcoCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
        ) {
            EcoAsyncImage(
                model = report.thumbUrl,
                contentDescription = "Foto del reporte de ${report.category.name}",
                modifier = Modifier
                    .size(72.dp)
                    .clip(EcoShape.md)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, EcoShape.md),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = report.category.name,
                    style = EcoType.titleMd,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatRelative(report.capturedAtEpochMs),
                    style = EcoType.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(EcoIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = EcoSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
        ) {
            PriorityChip(report.priority)
            StatusChip(report.status)
        }
        Text(
            "Puntaje ${report.priorityScore.roundToInt()} de 100",
            style = EcoType.bodySm,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        report.nearestZone?.let { zone ->
            Text(
                text = zone.distanceToEdgeM?.let {
                    "A ${it.roundToInt()} m de ${zone.name}"
                } ?: zone.name,
                style = EcoType.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (report.activeCount > 1) {
            Text(
                text = "${report.activeCount} reportes en este punto",
                style = EcoType.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
