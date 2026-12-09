package com.ecosoft.app.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoErrorState
import com.ecosoft.app.core.designsystem.component.EcoLoading
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.PriorityChip
import com.ecosoft.app.core.designsystem.component.StatusChip
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.ui.common.EcoAsyncImage
import com.ecosoft.app.ui.common.CitizenDestinations
import com.ecosoft.app.ui.common.EcoShell
import com.ecosoft.app.core.navigation.Destinations
import androidx.compose.material3.IconButton
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.ui.home.formatRelative
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import androidx.compose.runtime.snapshotFlow

/** "Mis reportes" (D5-T6): paginated, grouped by month, infinite scroll. */
@Composable
fun MyReportsScreen(
    onSelect: (String) -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenReport: (String) -> Unit,
    onStartCapture: () -> Unit,
    onOpenPending: () -> Unit,
    viewModel: MyReportsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    val lifecycleOwner = LocalLifecycleOwner.current

    // Status changes (from the notifications tray or another device) refresh
    // the list when the screen becomes visible again. The ViewModel skips the
    // first resume because its initial load already ran.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.onResumed()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last to listState.layoutInfo.totalItemsCount
        }
            .distinctUntilChanged()
            .filter { (last, total) -> total > 0 && last >= total - 3 }
            .collect { viewModel.loadMore() }
    }

    EcoShell(
        title = "Historial",
        destinations = CitizenDestinations,
        selectedRoute = Destinations.MY_REPORTS,
        onSelect = onSelect,
        actions = {
            IconButton(onClick = onOpenNotifications) {
                Icon(EcoIcons.Notifications, contentDescription = "Notificaciones")
            }
        },
    ) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainer)) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = EcoSpacing.page),
                horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
            ) {
                (listOf(null) + com.ecosoft.app.domain.model.ReportStatus.entries).forEach { status ->
                    com.ecosoft.app.core.designsystem.component.FilterPill(
                        status?.label ?: "Todos", state.status == status, { viewModel.filterByStatus(status) },
                    )
                }
            }
            com.ecosoft.app.ui.pending.OfflineBanner(onSee = onOpenPending)
            if (state.pending.isNotEmpty()) {
                Column(modifier = Modifier.padding(horizontal = EcoSpacing.page, vertical = EcoSpacing.sm)) {
                    Text(
                        text = "Pendientes de envío",
                        style = EcoType.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    state.pending.forEach { draft ->
                        EcoCard(
                            onClick = onOpenPending,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = EcoSpacing.xs),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = draft.categorySlug ?: "Reporte",
                                    style = EcoType.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                com.ecosoft.app.core.designsystem.component.FilterPill(
                                    label = "Pendiente de envío",
                                    selected = false,
                                    onClick = onOpenPending,
                                )
                            }
                        }
                    }
                }
            }
            when {
                state.loading -> EcoLoading(modifier = Modifier.padding(EcoSpacing.page), rows = 4)
                state.error != null -> EcoErrorState(
                    message = state.error.orEmpty(),
                    onRetry = viewModel::retry,
                    modifier = Modifier.padding(top = EcoSpacing.xl),
                )
                state.reports.isEmpty() -> EmptyReports(onStartCapture = onStartCapture)
                else -> {
                    Text(
                        text = "${state.total} reportes",
                        style = EcoType.caption,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = EcoSpacing.page),
                    )
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = EcoSpacing.page,
                            end = EcoSpacing.page,
                            top = EcoSpacing.sm,
                            bottom = EcoSpacing.xl,
                        ),
                        verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
                    ) {
                        state.groups.forEach { group ->
                            item(key = "month-${group.yearMonth}") {
                                Text(
                                    text = group.label,
                                    style = EcoType.titleMd,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(top = EcoSpacing.sm),
                                )
                            }
                            items(group.reports, key = { it.id }) { report ->
                                MyReportCard(
                                    report = report,
                                    onClick = { onOpenReport(report.id) },
                                )
                            }
                        }
                        if (state.loadingMore) {
                            item(key = "loading-more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(EcoSpacing.md),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyReports(onStartCapture: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(EcoSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
    ) {
        Icon(
            EcoIcons.Photo,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = "Aún no has creado reportes",
            style = EcoType.titleMd,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "Cuando reportes un punto de acumulación, aquí verás su estado.",
            style = EcoType.bodyMd,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        EcoPrimaryButton(text = "Reportar un punto", onClick = onStartCapture)
    }
}

@Composable
private fun MyReportCard(
    report: ReportSummary,
    onClick: () -> Unit,
) {
    EcoCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = EcoShape.md,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(72.dp),
            ) {
                if (report.thumbUrl != null) {
                    EcoAsyncImage(
                        model = report.thumbUrl,
                        contentDescription = "Foto del reporte de ${report.category.name}",
                        contentScale = ContentScale.Crop,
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
                    text = formatRelative(report.capturedAtEpochMs),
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
    }
}
