package com.ecosoft.app.ui.home

import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.ui.map.EcoMapView
import com.ecosoft.app.ui.map.MapMarkerPainter
import com.ecosoft.app.ui.map.MapUiState
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.Marker

@Composable
internal fun HomeMapPreview(reports: List<ReportSummary>, onOpenMap: () -> Unit) {
    val context = LocalContext.current
    val focus = reports.firstOrNull()?.location
    val palette = EcoTheme.colors
    val colors = mapOf(
        Priority.HIGH to palette.priorityHigh.toArgb(),
        Priority.MEDIUM to palette.priorityMedium.toArgb(),
        Priority.LOW to palette.priorityLow.toArgb(),
    )
    val viewport = if (focus == null) MapUiState.defaultViewport()
    else MapUiState.viewportAround(focus.latitude, focus.longitude, zoom = 15f)

    Box(Modifier.fillMaxWidth().height(232.dp).clip(EcoShape.xl)) {
        key(reports, colors) {
            EcoMapView(
                initialViewport = viewport,
                modifier = Modifier.fillMaxSize(),
                interactive = false,
                onMapReady = { map ->
                    reports.forEach { report ->
                        map.overlays.add(Marker(map).apply {
                            position = GeoPoint(report.location.latitude, report.location.longitude)
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            setInfoWindow(null)
                            icon = BitmapDrawable(
                                context.resources,
                                MapMarkerPainter.pin(
                                    context,
                                    colors.getValue(report.priority),
                                    report.category.name.take(1).uppercase(),
                                ),
                            )
                        })
                    }
                },
            )
        }
        Surface(
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            shape = EcoShape.full,
            color = MaterialTheme.colorScheme.surface,
        ) {
            EcoTextAction(text = "Abrir mapa", onClick = onOpenMap)
        }
        Text(
            "© OpenStreetMap contributors",
            style = EcoType.caption,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                .background(MaterialTheme.colorScheme.surface, EcoShape.sm)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
