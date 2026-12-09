package com.ecosoft.app.ui.municipal

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.FilterPill
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.domain.model.MunicipalFilters
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportCategory
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.domain.model.SensitiveZone
import java.util.concurrent.TimeUnit

/** D7-T3: six filter groups in one accessible sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InboxFiltersSheet(
    filters: MunicipalFilters,
    categories: List<ReportCategory>,
    zones: List<SensitiveZone>,
    onDismiss: () -> Unit,
    onApply: (MunicipalFilters) -> Unit,
    onClear: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var draft by remember(filters) { mutableStateOf(filters) }
    var dateDays by remember {
        mutableStateOf(
            filters.fromEpochMs?.let { from ->
                val days = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - from)
                days.toInt().takeIf { it in setOf(7, 30, 90) }
            },
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = EcoSpacing.page)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
        ) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(
                    text = "Filtros",
                    style = EcoType.headlineMd,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                EcoTextAction(text = "Limpiar", onClick = onClear)
            }

            FilterGroup("Prioridad") {
                FilterPill("Todas", draft.priorities.isEmpty(), {
                    draft = draft.copy(priorities = emptySet())
                })
                Priority.entries.forEach { priority ->
                    val color = when (priority) {
                        Priority.HIGH -> EcoTheme.colors.priorityHigh
                        Priority.MEDIUM -> EcoTheme.colors.priorityMedium
                        Priority.LOW -> EcoTheme.colors.priorityLow
                    }
                    FilterPill(
                        label = priority.label,
                        selected = priority in draft.priorities,
                        onClick = {
                            draft = draft.copy(
                                priorities = draft.priorities.toggle(priority),
                            )
                        },
                        indicatorColor = color,
                    )
                }
            }

            FilterGroup("Estado") {
                val allStatuses = ReportStatus.entries.toSet()
                FilterPill("Todos", draft.statuses == allStatuses, {
                    draft = draft.copy(statuses = allStatuses)
                })
                ReportStatus.entries.forEach { status ->
                    FilterPill(
                        label = status.label,
                        selected = status in draft.statuses,
                        onClick = {
                            draft = draft.copy(statuses = draft.statuses.toggle(status))
                        },
                    )
                }
            }

            FilterGroup("Corriente") {
                STREAMS.forEach { (code, label) ->
                    FilterPill(
                        label = label,
                        selected = code in draft.streams,
                        onClick = {
                            draft = draft.copy(streams = draft.streams.toggle(code))
                        },
                    )
                }
            }

            FilterGroup("Categoría") {
                FilterPill(
                    label = "Todas",
                    selected = draft.categoryId == null,
                    onClick = { draft = draft.copy(categoryId = null) },
                )
                categories.forEach { category ->
                    FilterPill(
                        label = category.name,
                        selected = draft.categoryId == category.id,
                        onClick = { draft = draft.copy(categoryId = category.id) },
                    )
                }
            }

            FilterGroup("Fecha") {
                FilterPill(
                    label = "Todo el historial",
                    selected = draft.fromEpochMs == 0L && draft.toEpochMs == null,
                    onClick = {
                        dateDays = null
                        draft = draft.copy(fromEpochMs = 0L, toEpochMs = null)
                    },
                )
                DATE_PRESETS.forEach { (days, label) ->
                    FilterPill(
                        label = label,
                        selected = dateDays == days && (days != null || draft.fromEpochMs == null),
                        onClick = {
                            dateDays = days
                            if (days == null) {
                                draft = draft.copy(fromEpochMs = null, toEpochMs = null)
                            } else {
                                val (from, to) = MunicipalInboxViewModel.dateWindow(days)
                                draft = draft.copy(fromEpochMs = from, toEpochMs = to)
                            }
                        },
                    )
                }
            }

            FilterGroup("Zona sensible") {
                FilterPill(
                    label = "Todas",
                    selected = draft.zoneId == null,
                    onClick = { draft = draft.copy(zoneId = null) },
                )
                zones.forEach { zone ->
                    FilterPill(
                        label = zone.name,
                        selected = draft.zoneId == zone.id,
                        onClick = { draft = draft.copy(zoneId = zone.id) },
                    )
                }
            }

            // Space for the sticky action area below.
            EcoPrimaryButton(
                text = "Aplicar filtros",
                onClick = { onApply(draft) },
                fullWidth = true,
                modifier = Modifier.padding(bottom = EcoSpacing.lg),
            )
        }
    }
}

@Composable
private fun FilterGroup(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
        Text(
            text = title,
            style = EcoType.labelLg,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
        ) {
            content()
        }
    }
}

private fun <T> Set<T>.toggle(value: T): Set<T> =
    if (contains(value)) this - value else this + value

private val STREAMS = listOf(
    "aprovechable" to "Aprovechables",
    "no_aprovechable" to "No aprovechables",
    "organico" to "Orgánicos",
    "peligroso" to "Peligrosos",
    "especial" to "Especial",
)

private val DATE_PRESETS = listOf(
    7 to "7 días",
    30 to "30 días",
    90 to "90 días",
    null to "Por defecto",
)
