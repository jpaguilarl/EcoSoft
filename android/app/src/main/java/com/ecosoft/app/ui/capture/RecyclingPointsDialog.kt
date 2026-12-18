package com.ecosoft.app.ui.capture

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.view.doOnLayout
import androidx.lifecycle.ViewModel
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.core.network.dto.LocationDto
import com.ecosoft.app.domain.model.GeoPoint
import com.ecosoft.app.domain.model.ReportCategory
import com.ecosoft.app.ui.map.EcoMapView
import com.ecosoft.app.ui.map.MapUiState
import com.ecosoft.app.ui.map.ReportPlaceOverlay
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import javax.inject.Inject
import kotlin.math.cos
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import org.osmdroid.util.BoundingBox
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.http.GET
import retrofit2.http.Query
import org.osmdroid.util.GeoPoint as OsmPoint

@Serializable
internal data class RecyclingPoint(
    val id: String,
    val name: String,
    val location: LocationDto,
    val address: String? = null,
    val schedule: String? = null,
    val acceptedStreams: List<String> = emptyList(),
    val acceptedCategoryIds: List<Int> = emptyList(),
    val sourceUrl: String? = null,
    val type: String = "centro_acopio",
) {
    fun osmPoint() = OsmPoint(location.latitude, location.longitude)
}

internal interface RecyclingPointsApi {
    @GET("recycling-points/published")
    suspend fun published(@Query("bbox") bbox: String): List<RecyclingPoint>

    @GET("recycling-points")
    suspend fun points(@Query("bbox") bbox: String): List<RecyclingPoint>
}

@HiltViewModel
internal class RecyclingPointsViewModel @Inject constructor(retrofit: Retrofit) : ViewModel() {
    private val api = retrofit.create(RecyclingPointsApi::class.java)

    suspend fun forMap(bbox: String): List<RecyclingPoint> = api.points(bbox)
        .filterNot { it.name.endsWith("(demo)", ignoreCase = true) }

    suspend fun nearby(origin: GeoPoint, category: ReportCategory, guest: Boolean): List<Pair<RecyclingPoint, Int>> {
        val latitudeSpan = 0.028
        val longitudeSpan = latitudeSpan / cos(Math.toRadians(origin.latitude)).coerceAtLeast(0.1)
        val bbox = listOf(
            (origin.longitude - longitudeSpan).coerceAtLeast(-180.0),
            (origin.latitude - latitudeSpan).coerceAtLeast(-90.0),
            (origin.longitude + longitudeSpan).coerceAtMost(180.0),
            (origin.latitude + latitudeSpan).coerceAtMost(90.0),
        ).joinToString(",")
        val start = OsmPoint(origin.latitude, origin.longitude)
        val points = if (guest) api.published(bbox) else forMap(bbox)
        return points
            .filter { category.id in it.acceptedCategoryIds || category.stream.code in it.acceptedStreams }
            .map { it to start.distanceToAsDouble(it.osmPoint()).toInt() }
            .filter { (_, distance) -> distance <= 3_000 }
            .sortedBy { (_, distance) -> distance }
            .take(8)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecyclingPointsDialog(
    origin: GeoPoint,
    category: ReportCategory,
    guest: Boolean,
    onDismiss: () -> Unit,
    viewModel: RecyclingPointsViewModel = androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel(),
) {
    val context = LocalContext.current
    val reportPinColor = MaterialTheme.colorScheme.primary.toArgb()
    var points by remember(origin, category.id) { mutableStateOf<List<Pair<RecyclingPoint, Int>>?>(null) }
    var failed by remember(origin, category.id) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    var selected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(origin, category.id, guest, retry) {
        points = null
        failed = false
        points = try {
            withTimeoutOrNull(10_000) { viewModel.nearby(origin, category, guest) }
        } catch (_: IOException) {
            null
        } catch (_: HttpException) {
            null
        }
        failed = points == null
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 560.dp).verticalScroll(rememberScrollState())
                .padding(horizontal = EcoSpacing.page).padding(bottom = EcoSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
        ) {
            Text("Puntos de reciclaje", style = EcoType.headlineLg)
            Text("${category.name} · hasta 3 km del lugar marcado", style = EcoType.bodyMd,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            when {
                failed -> {
                    Text("No pudimos consultar los puntos. Revisa si tienes conexión.")
                    EcoTextAction("Reintentar", { retry++ })
                }
                points == null -> Text("Buscando puntos cercanos…", style = EcoType.bodyMd)
                points.orEmpty().isEmpty() -> Text("El directorio no tiene puntos cercanos para este material.", style = EcoType.bodyMd)
                else -> {
                    val nearby = points.orEmpty()
                    key(nearby.map { it.first.id }) {
                        Box(Modifier.fillMaxWidth().height(170.dp).clip(EcoShape.md)) {
                            EcoMapView(
                                initialViewport = MapUiState.viewportAround(origin.latitude, origin.longitude, 14f),
                                modifier = Modifier.fillMaxSize(),
                                onMapReady = { map ->
                                    val bounds = BoundingBox.fromGeoPoints(
                                        nearby.map { it.first.osmPoint() } + OsmPoint(origin.latitude, origin.longitude),
                                    )
                                    map.overlays.add(ReportPlaceOverlay(origin, null, reportPinColor, map.resources.displayMetrics.density))
                                    nearby.forEach { (point, _) ->
                                        map.addRecyclingMarker(point) { selected = point.id }
                                    }
                                    map.doOnLayout {
                                        map.zoomToBoundingBox(bounds, false, (22 * map.resources.displayMetrics.density).toInt(), 16.5, 0L)
                                    }
                                },
                            )
                            Text("© OpenStreetMap contributors", style = EcoType.caption,
                                modifier = Modifier.align(Alignment.BottomStart).background(MaterialTheme.colorScheme.surface))
                        }
                    }
                    val highlighted = nearby.firstOrNull { it.first.id == selected }
                    (listOfNotNull(highlighted) + nearby.filterNot { it.first.id == selected }).forEach { (point, distance) ->
                        EcoCard(modifier = Modifier.fillMaxWidth()) {
                            Text(point.name, style = EcoType.titleMd)
                            Text(if (distance < 1000) "Aprox. $distance m" else "Aprox. ${"%.1f".format(distance / 1000.0)} km",
                                style = EcoType.labelMd)
                            RecyclingPointInfo(point)
                        }
                    }
                }
            }
            EcoTextAction("Consultar la guía del MINAM", {
                context.openUri(Uri.parse("https://perulimpio.minam.gob.pe/yo-reciclo/"))
            })
        }
    }
}

@Composable
internal fun RecyclingPointInfo(point: RecyclingPoint) {
    val context = LocalContext.current
    point.address?.let { Text(it, style = EcoType.bodyMd) }
    point.schedule?.let { Text(it, style = EcoType.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    EcoTextAction("Cómo llegar", {
        val coordinates = "${point.location.latitude},${point.location.longitude}"
        if (!context.openUri(Uri.parse("geo:$coordinates?q=$coordinates(${Uri.encode(point.name)})"))) {
            context.openUri(Uri.parse("https://www.openstreetmap.org/?mlat=${point.location.latitude}&mlon=${point.location.longitude}#map=18/${point.location.latitude}/${point.location.longitude}"))
        }
    })
    point.sourceUrl?.let { url ->
        EcoTextAction("Ver fuente", { context.openUri(Uri.parse(url)) })
    }
}

internal fun MapView.addRecyclingMarker(point: RecyclingPoint, onClick: () -> Unit): Marker {
    val size = (34 * resources.displayMetrics.density).toInt().coerceAtLeast(28)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val half = size / 2f
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
    canvas.drawRoundRect(1f, 1f, size - 1f, size - 1f, 8f, 8f, paint)
    paint.color = android.graphics.Color.rgb(14, 106, 94)
    canvas.drawRoundRect(3f, 3f, size - 3f, size - 3f, 7f, 7f, paint)
    paint.color = android.graphics.Color.WHITE
    paint.textSize = size * 0.54f
    paint.textAlign = Paint.Align.CENTER
    canvas.drawText("R", half, half - (paint.ascent() + paint.descent()) / 2, paint)
    return Marker(this).apply {
        position = point.osmPoint()
        icon = BitmapDrawable(resources, bitmap)
        title = point.name
        setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
        setOnMarkerClickListener { _, _ -> onClick(); true }
        overlays.add(this)
    }
}

private fun Context.openUri(uri: Uri): Boolean = try {
    startActivity(Intent(Intent.ACTION_VIEW, uri))
    true
} catch (_: ActivityNotFoundException) {
    false
}
