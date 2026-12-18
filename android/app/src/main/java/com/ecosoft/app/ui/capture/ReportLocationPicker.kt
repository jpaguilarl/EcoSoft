package com.ecosoft.app.ui.capture

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.ui.map.EcoMapView
import com.ecosoft.app.ui.map.MapUiState
import com.ecosoft.app.ui.map.ReportPlaceOverlay
import com.ecosoft.app.ui.map.rememberReportPlace
import com.ecosoft.app.domain.model.GeoPoint
import org.osmdroid.views.MapView

@Composable
internal fun ReportLocationPicker(
    latitude: Double?,
    longitude: Double?,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double) -> Unit,
    markingStart: Boolean = false,
    startOfExtent: GeoPoint? = null,
    error: String? = null,
    pointTitle: String = "Marca el lugar del reporte",
    pointDescription: String = "Mueve el mapa hasta ubicar el punto donde están los residuos.",
) {
    val initialViewport = remember {
        if (latitude != null && longitude != null) {
            MapUiState.viewportAround(latitude, longitude, zoom = 17f)
        } else {
            MapUiState.defaultViewport()
        }
    }
    var centerLat by rememberSaveable { mutableStateOf((initialViewport.north + initialViewport.south) / 2) }
    var centerLng by rememberSaveable { mutableStateOf((initialViewport.east + initialViewport.west) / 2) }
    var zoom by rememberSaveable { mutableStateOf(initialViewport.zoom) }
    var mapView by remember { mutableStateOf<MapView?>(null) }
    val restoredViewport = remember { MapUiState.viewportAround(centerLat, centerLng, zoom) }
    val endOfExtent = startOfExtent != null
    val place = rememberReportPlace(GeoPoint(centerLat, centerLng, null, 0), settleMs = 450)
    val ink = MaterialTheme.colorScheme.primary.toArgb()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.safeDrawingPadding()) {
                Row(
                    modifier = Modifier.padding(horizontal = EcoSpacing.sm, vertical = EcoSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(EcoIcons.Close, contentDescription = "Cancelar selección")
                    }
                    Column(modifier = Modifier.padding(start = EcoSpacing.sm, end = EcoSpacing.md)) {
                        Text(
                            when {
                                endOfExtent -> "Marca el fin del tramo"
                                markingStart -> "Marca el inicio del tramo"
                                else -> pointTitle
                            },
                            style = EcoType.titleMd,
                        )
                        Text(
                            when {
                                endOfExtent -> "Mueve el pin al fin de la acumulación. La letra A indica el inicio."
                                markingStart -> "Mueve el mapa hasta que el pin esté donde empieza la acumulación."
                                else -> pointDescription
                            },
                            style = EcoType.bodySm,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    EcoMapView(
                        initialViewport = restoredViewport,
                        modifier = Modifier.fillMaxSize(),
                        onMapReady = { map ->
                            mapView = map
                            startOfExtent?.let { start ->
                                map.overlays.add(ReportPlaceOverlay(
                                    start, null, ink, map.resources.displayMetrics.density,
                                    selectedEnd = { map.mapCenter },
                                ))
                            }
                        },
                        onViewportChanged = { viewport ->
                            mapView?.mapCenter?.let { center ->
                                centerLat = center.latitude
                                centerLng = center.longitude
                                zoom = viewport.zoom
                            }
                        },
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(10.dp)
                            .background(MaterialTheme.colorScheme.surface, CircleShape),
                    ) {
                        Box(Modifier.size(4.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                    }
                    Icon(
                        EcoIcons.Location,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.Center).offset(y = (-20).dp).size(48.dp),
                    )
                    Surface(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(EcoSpacing.md),
                        shape = EcoShape.md,
                        shadowElevation = 2.dp,
                    ) {
                        Column {
                            IconButton(
                                onClick = { mapView?.controller?.zoomIn() },
                                modifier = Modifier.semantics { contentDescription = "Acercar mapa" },
                            ) { Text("+", style = EcoType.headlineMd) }
                            IconButton(
                                onClick = { mapView?.controller?.zoomOut() },
                                modifier = Modifier.semantics { contentDescription = "Alejar mapa" },
                            ) { Text("−", style = EcoType.headlineMd) }
                        }
                    }
                    Text(
                        "© OpenStreetMap contributors",
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(EcoSpacing.sm)
                            .background(MaterialTheme.colorScheme.surface, EcoShape.sm)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        style = EcoType.caption,
                    )
                }
                Column(
                    modifier = Modifier.padding(EcoSpacing.page),
                    verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
                ) {
                    Text(
                        text = when {
                            endOfExtent -> "B · Fin del tramo"
                            markingStart -> "A · Inicio del tramo"
                            else -> "Dirección del pin"
                        },
                        style = EcoType.labelLg,
                    )
                    Text(
                        text = place.address ?: if (place.loading) "Buscando la dirección…"
                            else "Sin dirección disponible. Verifica el lugar con el pin.",
                        style = EcoType.bodyMd,
                    )
                    place.municipality?.let {
                        Text(it, style = EcoType.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = EcoType.bodySm) }
                    EcoPrimaryButton(
                        text = when {
                            endOfExtent -> "Confirmar fin del tramo"
                            markingStart -> "Confirmar inicio del tramo"
                            else -> "Confirmar este punto"
                        },
                        onClick = {
                            mapView?.mapCenter?.let { center ->
                                onConfirm(center.latitude, center.longitude)
                            }
                        },
                        enabled = mapView != null,
                        fullWidth = true,
                    )
                }
            }
        }
    }
}
