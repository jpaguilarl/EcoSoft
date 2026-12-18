package com.ecosoft.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.PriorityChip
import com.ecosoft.app.core.designsystem.component.StatusChip
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.ui.common.EcoAsyncImage
import com.ecosoft.app.core.designsystem.theme.streamFor
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.core.network.CitizenActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ecosoft.app.ui.common.CitizenDestinations
import com.ecosoft.app.ui.common.EcoShell
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Home with a map preview, capture action, recent reports, and categories. */
@Composable
fun HomeScreen(
    selectedRoute: String?,
    onSelect: (String) -> Unit,
    onStartCapture: () -> Unit,
    onContinueDraft: (String) -> Unit,
    onOpenMap: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenReport: (String) -> Unit,
    onOpenCategories: () -> Unit,
    onOpenPending: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenRewards: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    // Refresh the unread badge when returning from the notifications tray.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshUnread() }

    EcoShell(
        title = "EcoSoft",
        destinations = CitizenDestinations,
        selectedRoute = selectedRoute,
        onSelect = onSelect,
        showBrand = true,
        actions = {
            IconButton(onClick = onOpenNotifications) {
                BadgedBox(badge = {
                    if (state.unreadCount > 0) {
                        Badge { Text(text = state.unreadCount.toString()) }
                    }
                }) {
                    Icon(
                        imageVector = EcoIcons.Notifications,
                        contentDescription = "Notificaciones",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = EcoSpacing.page)
                .padding(top = EcoSpacing.sm, bottom = EcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
        ) {
            com.ecosoft.app.ui.pending.OfflineBanner(onSee = onOpenPending)
            CitizenActivityCard(
                name = state.user?.displayName?.trim()?.substringBefore(' '),
                activity = state.activity,
                onOpenRewards = onOpenRewards,
                onOpenHistory = onOpenHistory,
            )
            HomeMapPreview(state.recent, onOpenMap = onOpenMap)
            EcoPrimaryButton(
                text = "Reportar incidencia",
                onClick = onStartCapture,
                fullWidth = true,
                icon = EcoIcons.Photo,
                emphasized = true,
            )

            com.ecosoft.app.core.designsystem.component.EcoTextAction(
                text = "Reportes guardados",
                onClick = onOpenPending,
            )

            state.pendingDraft?.let { draft ->
                EcoCard(
                    onClick = { onContinueDraft(draft.clientUuid) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Tienes un reporte sin terminar",
                        style = EcoType.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Continúa donde lo dejaste",
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Tus reportes recientes",
                    style = EcoType.titleMd,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                com.ecosoft.app.core.designsystem.component.EcoTextAction(
                    text = "Ver todas",
                    onClick = onOpenHistory,
                )
            }
            when {
                state.loading -> com.ecosoft.app.core.designsystem.component.EcoLoading(rows = 2)
                state.recent.isEmpty() -> EcoCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Aún no has creado reportes",
                        style = EcoType.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Cuando reportes un punto, aquí verás su estado.",
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> state.recent.forEach { report ->
                    RecentReportCard(
                        report = report,
                        onClick = { onOpenReport(report.id) },
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Categorías",
                    style = EcoType.titleMd,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                com.ecosoft.app.core.designsystem.component.EcoTextAction(
                    text = "Ver todas",
                    onClick = onOpenCategories,
                )
            }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
                contentPadding = PaddingValues(vertical = EcoSpacing.xs),
            ) {
                items(state.categoryChips, key = { it.slug }) { category ->
                    val streamColors = EcoTheme.colors.streamFor(category.stream.colorToken)
                    Surface(
                        onClick = onOpenCategories,
                        shape = EcoShape.full,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier.semantics {
                            contentDescription = "${category.name}, corriente ${category.stream.name}"
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = EcoSpacing.md, vertical = EcoSpacing.sm),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .then(Modifier)
                                    .background(streamColors.color),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = category.name,
                                style = EcoType.labelMd,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentReportCard(
    report: ReportSummary,
    onClick: () -> Unit,
) {
    EcoCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = EcoShape.md,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(56.dp),
            ) {
                if (report.thumbUrl != null) {
                    EcoAsyncImage(
                        model = report.thumbUrl,
                        contentDescription = "Foto del reporte de ${report.category.name}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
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

internal fun formatRelative(epochMs: Long): String {
    if (epochMs <= 0) return ""
    val diff = System.currentTimeMillis() - epochMs
    val minutes = diff / 60_000
    return when {
        minutes < 1 -> "Ahora"
        minutes < 60 -> "Hace ${minutes} min"
        minutes < 24 * 60 -> "Hace ${minutes / 60} h"
        minutes < 7 * 24 * 60 -> "Hace ${minutes / (24 * 60)} d"
        else -> SimpleDateFormat("d MMM yyyy", Locale.forLanguageTag("es")).format(Date(epochMs))
    }
}

@Composable
private fun CitizenActivityCard(
    name: String?,
    activity: CitizenActivity?,
    onOpenRewards: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    Surface(
        shape = EcoShape.md,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(EcoSpacing.md),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
        ) {
            Text(name?.takeIf { it.isNotBlank() }?.let { "Hola, $it" } ?: "Tu actividad", style = EcoType.headlineLg)
            EcoCard(onClick = onOpenRewards, modifier = Modifier.fillMaxWidth()) {
                Text(activity?.balance?.toString() ?: "—", style = EcoType.headlineLg)
                Text("Ecopuntos disponibles", style = EcoType.bodyMd)
            }
            EcoCard(onClick = onOpenHistory, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm)) {
                    ActivityCount(activity?.submitted, "Enviados", Modifier.weight(1f))
                    ActivityCount(activity?.resolved, "Resueltos", Modifier.weight(1f))
                    ActivityCount(activity?.accredited, "Validados", Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ActivityCount(count: Int?, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(count?.toString() ?: "—", style = EcoType.headlineMd)
        Text(label, style = EcoType.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
