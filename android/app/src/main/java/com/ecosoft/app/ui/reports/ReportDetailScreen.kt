package com.ecosoft.app.ui.reports

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoErrorState
import com.ecosoft.app.core.designsystem.component.EcoLoading
import com.ecosoft.app.core.designsystem.component.EcoSecondaryButton
import com.ecosoft.app.core.designsystem.component.FilterPill
import com.ecosoft.app.core.designsystem.component.PriorityChip
import com.ecosoft.app.core.designsystem.component.StatusChip
import com.ecosoft.app.core.designsystem.component.StreamBadge
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.ui.common.EcoAsyncImage
import com.ecosoft.app.domain.map.ReportGrouping
import com.ecosoft.app.domain.model.ReportDetail
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.core.designsystem.theme.reportStatusColors
import com.ecosoft.app.domain.model.WasteStream
import android.graphics.drawable.BitmapDrawable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.ecosoft.app.domain.map.MapViewport
import com.ecosoft.app.ui.map.EcoMapView
import com.ecosoft.app.ui.map.MapMarkerPainter
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Detalle (D5-T5): photo, category + normative stream, chips, timeline, map,
 * AI labels, notes and the citizen-facing priority reason. Never shows who
 * reported it.
 */
@Composable
fun ReportDetailScreen(
    reportId: String,
    onBack: () -> Unit,
    onOpenMap: (latitude: Double, longitude: Double) -> Unit,
    viewModel: ReportDetailViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        when {
            state.loading -> EcoLoading(modifier = Modifier.padding(EcoSpacing.page), rows = 4)
            state.error != null -> EcoErrorState(
                message = state.error.orEmpty(),
                onRetry = viewModel::retry,
                modifier = Modifier.align(Alignment.Center),
            )
            state.detail != null -> DetailContent(
                detail = state.detail!!,
                priorityReason = state.priorityReason,
                onOpenMap = onOpenMap,
            )
        }
        if (!state.notFound) {
            Surface(
                onClick = onBack,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                modifier = Modifier
                    .padding(EcoSpacing.md)
                    .size(48.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(EcoIcons.Back, contentDescription = "Volver")
                }
            }
        }
    }
}

@Composable
internal fun DetailContent(
    detail: ReportDetail,
    priorityReason: String,
    onOpenMap: (Double, Double) -> Unit,
    examplePhoto: Int? = null,
    exampleArea: String? = null,
) {
    val dateFormat = rememberDateFormatter()
    var photoOpen by rememberSaveable { mutableStateOf(false) }
    val hasPhoto = examplePhoto != null || detail.imageUrl != null
    if (photoOpen && hasPhoto) {
        Dialog(onDismissRequest = { photoOpen = false }) {
            Surface(shape = EcoShape.lg) {
                Column {
                    DetailPhoto(
                        url = detail.imageUrl,
                        examplePhoto = examplePhoto,
                        contentDescription = "Fotografía ampliada del reporte",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().height(340.dp),
                    )
                    EcoSecondaryButton(
                        text = "Cerrar foto",
                        onClick = { photoOpen = false },
                        modifier = Modifier.fillMaxWidth().padding(EcoSpacing.md),
                    )
                }
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(bottom = EcoSpacing.xl),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(EcoShape.lg),
        ) {
            if (hasPhoto) {
                DetailPhoto(
                    url = detail.imageUrl,
                    examplePhoto = examplePhoto,
                    contentDescription = "Foto del reporte de ${detail.category.name}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clickable(onClickLabel = "Ampliar foto") {
                        photoOpen = true
                    },
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(EcoIcons.Photo, contentDescription = null, modifier = Modifier.size(48.dp))
                }
            }
        }

        Column(
            modifier = Modifier.padding(EcoSpacing.page),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
        ) {
            Text(
                text = detail.category.name,
                style = EcoType.headlineLg,
                color = MaterialTheme.colorScheme.onSurface,
            )
            StreamBadge(stream = streamEnumFor(detail.category.stream.code))
            Text(
                text = "Corriente: ${detail.category.stream.name} · ${detail.category.stream.color}",
                style = EcoType.bodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = dateFormat.format(Date(detail.capturedAtEpochMs)),
                style = EcoType.bodySm,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
                PriorityChip(detail.priority)
                StatusChip(detail.status)
            }

            SectionTitle("Estado")
            Timeline(detail = detail, dateFormat = dateFormat)

            SectionTitle("Ubicación")
            exampleArea?.let { Text(it, style = EcoType.bodyMd) }
            LocationCard(detail = detail, onOpenMap = onOpenMap)

            if (detail.aiLabels.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = EcoShape.lg,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(EcoSpacing.md)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                EcoIcons.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Spacer(Modifier.width(EcoSpacing.sm))
                            Text(
                                text = "Analizado con IA",
                                style = EcoType.titleMd,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        Spacer(Modifier.height(EcoSpacing.xs))
                        Row(horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
                            detail.aiLabels.take(3).forEach { label ->
                                FilterPill(
                                    label = "${label.text} ${(label.confidence * 100).toInt()}%",
                                    selected = false,
                                    onClick = {},
                                )
                            }
                        }
                    }
                }
            }

            if (!detail.notes.isNullOrBlank()) {
                SectionTitle("Notas")
                Text(
                    text = detail.notes,
                    style = EcoType.bodyMd,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            SectionTitle("Prioridad")
            Text("Severidad ${detail.severity.label} · Puntaje ${detail.priorityScore}/100", style = EcoType.bodyMd)
            if (exampleArea == null) com.ecosoft.app.ui.common.ReportAssistant(detail = detail)
            Text(
                text = priorityReason,
                style = EcoType.bodyMd,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (detail.activeCount > 1) {
                Text(
                    text = "${detail.activeCount} reportes activos en este punto (radio ${detail.clusterRadiusM} m)",
                    style = EcoType.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            EcoSecondaryButton(
                text = "Ver en el mapa",
                onClick = { onOpenMap(detail.location.latitude, detail.location.longitude) },
                fullWidth = true,
            )
        }
    }
}

@Composable
private fun DetailPhoto(
    url: String?,
    examplePhoto: Int?,
    contentDescription: String,
    contentScale: ContentScale,
    modifier: Modifier,
) {
    if (examplePhoto != null) {
        Image(painterResource(examplePhoto), contentDescription, modifier, contentScale = contentScale)
    } else {
        EcoAsyncImage(url, contentDescription, modifier, contentScale)
    }
}

@Composable
private fun Timeline(detail: ReportDetail, dateFormat: SimpleDateFormat) {
    val reached = detail.timeline.map { it.toStatus }.toSet()
    val steps = listOf(
        ReportStatus.PENDING to "Reporte recibido",
        ReportStatus.IN_ATTENTION to "En atención",
        ReportStatus.RESOLVED to "Resuelto",
    )
    Column(verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm)) {
        steps.forEachIndexed { index, (status, label) ->
            val event = detail.timeline.lastOrNull { it.toStatus == status }
            val isReached = status in reached
            Row(verticalAlignment = Alignment.Top) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .background(
                                if (isReached) reportStatusColors(status).color
                                else MaterialTheme.colorScheme.outlineVariant,
                                CircleShape,
                            ),
                    )
                    if (index < steps.lastIndex) {
                        Box(
                            modifier = Modifier
                                .width(2.dp)
                                .height(28.dp)
                                .background(
                                    if (isReached) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                ),
                        )
                    }
                }
                Spacer(Modifier.width(EcoSpacing.md))
                Column(modifier = Modifier.padding(bottom = EcoSpacing.sm)) {
                    Text(
                        text = label,
                        style = EcoType.labelLg,
                        color = if (isReached) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (event != null) {
                        Text(
                            text = dateFormat.format(Date(event.createdAtEpochMs)),
                            style = EcoType.caption,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        event.note?.let { note ->
                            Text(
                                text = note,
                                style = EcoType.caption,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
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
private fun LocationCard(detail: ReportDetail, onOpenMap: (Double, Double) -> Unit) {
    EcoCard(modifier = Modifier.fillMaxWidth()) {
        val markerColor = MaterialTheme.colorScheme.primary.toArgb()
        EcoMapView(
            initialViewport = MapViewport(
                north = detail.location.latitude + 0.003,
                south = detail.location.latitude - 0.003,
                east = detail.location.longitude + 0.003,
                west = detail.location.longitude - 0.003,
                zoom = 16f,
            ),
            interactive = false,
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .semantics {
                    contentDescription = "Ubicación aproximada del reporte de ${detail.category.name}"
                },
            onMapReady = { map -> map.addReportMarker(detail, markerColor) },
        )
        Text(
            text = "© OpenStreetMap contributors",
            style = EcoType.caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.height(EcoSpacing.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                EcoIcons.MyLocation,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(EcoSpacing.sm))
            Text(
                text = "%.6f, %.6f".format(
                    Locale.ROOT,
                    detail.location.latitude,
                    detail.location.longitude,
                ),
                style = EcoType.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            com.ecosoft.app.core.designsystem.component.EcoTextAction(
                text = "Ver en el mapa",
                onClick = { onOpenMap(detail.location.latitude, detail.location.longitude) },
            )
        }
        detail.location.accuracyM?.let { accuracy ->
            Text(
                text = "Precisión ±${accuracy.toInt()} m",
                style = EcoType.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = EcoType.titleMd,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = EcoSpacing.sm),
    )
}

@Composable
private fun rememberDateFormatter(): SimpleDateFormat =
    androidx.compose.runtime.remember {
        SimpleDateFormat("d MMM yyyy, HH:mm", Locale.forLanguageTag("es"))
    }

private fun streamEnumFor(code: String): WasteStream = when (code) {
    "aprovechable" -> WasteStream.APROVECHABLE
    "no_aprovechable" -> WasteStream.NO_APROVECHABLE
    "organico" -> WasteStream.ORGANICO
    "peligroso" -> WasteStream.PELIGROSO
    else -> WasteStream.ESPECIAL
}

/** Static mini-map marker (the detail card owns the single overlay). */
private fun MapView.addReportMarker(detail: ReportDetail, color: Int) {
    if (overlays.any { it is Marker }) return
    overlays.add(
        Marker(this).apply {
            position = GeoPoint(detail.location.latitude, detail.location.longitude)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = BitmapDrawable(
                resources,
                MapMarkerPainter.pin(
                    context = context,
                    color = color,
                    label = detail.category.name.take(1).uppercase(),
                ),
            )
            setInfoWindow(null)
            setOnMarkerClickListener { _, _ -> true }
        },
    )
    invalidate()
}
