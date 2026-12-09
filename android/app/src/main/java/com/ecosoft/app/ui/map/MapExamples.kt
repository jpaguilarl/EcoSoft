package com.ecosoft.app.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ecosoft.app.R
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoTopBar
import com.ecosoft.app.core.designsystem.component.PriorityChip
import com.ecosoft.app.core.designsystem.component.StatusChip
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.domain.model.CategoryRef
import com.ecosoft.app.domain.model.GeoPoint
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportDetail
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.domain.model.Severity
import com.ecosoft.app.domain.model.StatusEvent
import com.ecosoft.app.domain.model.StreamInfo
import com.ecosoft.app.domain.repository.MapReportFilters
import com.ecosoft.app.ui.reports.DetailContent
import java.util.concurrent.TimeUnit

internal data class MapExample(
    val number: Int,
    val name: String,
    val area: String,
    val latitude: Double,
    val longitude: Double,
    val photo: Int,
    val category: CategoryRef,
    val priority: Priority,
    val severity: Severity,
    val score: Double,
    val status: ReportStatus,
    val note: String,
    val reason: String,
) {
    private val capturedAt = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(number.toLong() + 1)

    fun matches(priorities: Set<Priority>, filters: MapReportFilters): Boolean =
        (priorities.isEmpty() || priority in priorities) &&
            (filters.status == null || status == filters.status) &&
            filters.zoneId == null &&
            (filters.days == null || capturedAt >= System.currentTimeMillis() - TimeUnit.DAYS.toMillis(filters.days))

    fun toDetail(): ReportDetail {
        val history = listOf(StatusEvent(ReportStatus.PENDING, null, null, capturedAt)) +
            if (status != ReportStatus.PENDING) {
                listOf(StatusEvent(status, ReportStatus.PENDING, "Se programó la revisión del punto.", capturedAt + 3_600_000L))
            } else emptyList()
        return ReportDetail(
            id = "example-$number",
            category = category,
            imageUrl = null,
            thumbUrl = null,
            location = GeoPoint(latitude, longitude, null, capturedAt),
            capturedAtEpochMs = capturedAt,
            createdAtEpochMs = capturedAt,
            severity = severity,
            status = status,
            priority = priority,
            priorityScore = score,
            activeCount = 1,
            clusterRadiusM = 50,
            aiLabels = emptyList(),
            aiSuggested = false,
            notes = note,
            timeline = history,
        )
    }
}

private val recoverable = StreamInfo("aprovechable", "Aprovechables", "Verde", "verde")
internal val mapExamples = listOf(
    MapExample(1, "Bolsas que bloquean la vereda", "Lima", -12.0498, -77.0902,
        R.drawable.map_example_high,
        CategoryRef(11, "mixtos", "Residuos mixtos", "waste",
            StreamInfo("no_aprovechable", "No aprovechables", "Negro", "negro")),
        Priority.HIGH, Severity.HIGH, 82.0, ReportStatus.PENDING,
        "Varias bolsas rotas ocupan gran parte de la vereda.", "Severidad alta, cercanía a una zona sensible y acumulaciones repetidas en el sector."),
    MapExample(2, "Botellas y envoltorios junto a un muro", "Lima", -12.0554, -77.0814,
        R.drawable.map_example_medium,
        CategoryRef(8, "plasticos", "Plásticos y envases", "recycle", recoverable),
        Priority.MEDIUM, Severity.MEDIUM, 44.0, ReportStatus.IN_ATTENTION,
        "Se ven botellas y envoltorios. La vereda todavía se puede usar.", "La acumulación es moderada y está cerca de una zona de tránsito vecinal."),
    MapExample(3, "Cartones apilados al borde de la vereda", "Lima", -12.0588, -77.0929,
        R.drawable.map_example_low,
        CategoryRef(12, "papel", "Papel y cartón", "paper", recoverable),
        Priority.LOW, Severity.LOW, 6.0, ReportStatus.PENDING,
        "Dos cajas aplanadas junto al muro dejan libre el paso.", "La cantidad es pequeña, el paso está libre y el punto está alejado de zonas sensibles."),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MapExamplePreview(example: MapExample, onDismiss: () -> Unit, onDetails: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(
            Modifier.fillMaxWidth().padding(start = EcoSpacing.page, end = EcoSpacing.page, bottom = EcoSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
        ) {
            Image(
                painter = painterResource(example.photo),
                contentDescription = example.name,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f).clip(EcoShape.lg),
                contentScale = ContentScale.Crop,
            )
            Text(example.name, style = EcoType.headlineMd)
            PriorityChip(example.priority)
            StatusChip(example.status)
            EcoPrimaryButton("Ver más detalles", onDetails, fullWidth = true)
        }
    }
}

@Composable
internal fun MapExampleDetail(example: MapExample, onDismiss: () -> Unit, onMap: (Double, Double) -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                EcoTopBar("Detalle del reporte", navigationIcon = EcoIcons.Back, onNavigationClick = onDismiss)
                DetailContent(
                    detail = example.toDetail(),
                    priorityReason = example.reason,
                    onOpenMap = onMap,
                    examplePhoto = example.photo,
                    exampleArea = example.area,
                )
            }
        }
    }
}
