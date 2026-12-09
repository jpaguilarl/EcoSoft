package com.ecosoft.app.ui.map

import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorMatrix
import android.view.ViewOutlineProvider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.ecosoft.app.core.designsystem.theme.LocalEcoDarkTheme
import com.ecosoft.app.domain.map.GeoBounds
import com.ecosoft.app.domain.map.MAX_MAP_ZOOM
import com.ecosoft.app.domain.map.MIN_MAP_ZOOM
import com.ecosoft.app.domain.map.MapViewport
import com.ecosoft.app.domain.map.mapViewportOf
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView

/**
 * osmdroid Compose host (replaces maps-compose).
 *
 * The MapView is created once and detached when the screen leaves composition.
 * Viewport changes are forwarded to the existing 400 ms debounce in the
 * ViewModel, so scrolling stays cheap and network calls stay batched.
 */
@Composable
fun EcoMapView(
    initialViewport: MapViewport,
    modifier: Modifier = Modifier,
    interactive: Boolean = true,
    onViewportChanged: (MapViewport) -> Unit = {},
    onMapReady: (MapView) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentViewportCallback by rememberUpdatedState(onViewportChanged)
    val currentReadyCallback by rememberUpdatedState(onMapReady)
    val darkTheme = LocalEcoDarkTheme.current
    val loadingColor = MaterialTheme.colorScheme.surfaceContainer.toArgb()
    val gridColor = MaterialTheme.colorScheme.outlineVariant.toArgb()

    val mapView = remember {
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setTilesScaledToDpi(true)
            setMultiTouchControls(interactive)
            setBuiltInZoomControls(false)
            outlineProvider = ViewOutlineProvider.BOUNDS
            clipToOutline = true
            setUseDataConnection(true)
            setHorizontalMapRepetitionEnabled(false)
            setVerticalMapRepetitionEnabled(false)
            minZoomLevel = MIN_MAP_ZOOM.toDouble()
            maxZoomLevel = MAX_MAP_ZOOM.toDouble()
            // Static maps must not steal the parent's scroll gestures.
            if (!interactive) {
                setOnTouchListener { _, _ -> true }
            }
            controller.setZoom(initialViewport.zoom.toDouble())
            runCatching {
                controller.setCenter(
                    GeoPoint(
                        (initialViewport.north + initialViewport.south) / 2,
                        (initialViewport.east + initialViewport.west) / 2,
                    ),
                )
            }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mapView.onPause() }
            runCatching { mapView.onDetach() }
        }
    }

    DisposableEffect(mapView) {
        val listener = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                mapView.emitViewport(currentViewportCallback)
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                mapView.emitViewport(currentViewportCallback)
                return false
            }
        }
        mapView.addMapListener(listener)
        currentReadyCallback(mapView)
        mapView.post { mapView.emitViewport(currentViewportCallback) }
        onDispose { mapView.removeMapListener(listener) }
    }

    LaunchedEffect(mapView) {
        mapView.postDelayed(
            { if (mapView.width > 0) mapView.emitViewport(currentViewportCallback) },
            INITIAL_LAYOUT_DELAY_MS,
        )
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
        update = {
            it.mapOverlay.setColorFilter(if (darkTheme) darkTileFilter else lightTileFilter)
            it.mapOverlay.setLoadingBackgroundColor(loadingColor)
            it.mapOverlay.setLoadingLineColor(gridColor)
            it.invalidate()
        },
    )
}

// Apply the night palette to tiles only. Report pins and selection overlays
// retain their semantic colors and attribution stays readable.
private val lightTileFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
private val darkTileFilter = ColorMatrixColorFilter(
    floatArrayOf(
        -0.16f, -0.49f, -0.07f, 0f, 218f,
        -0.16f, -0.49f, -0.07f, 0f, 218f,
        -0.16f, -0.49f, -0.07f, 0f, 218f,
         0f,     0f,     0f,    1f,   0f,
    ),
)

private fun MapView.emitViewport(onChanged: (MapViewport) -> Unit) {
    val bounds = boundingBox ?: return
    val viewport = mapViewportOf(
        bounds = GeoBounds(
            north = bounds.latNorth,
            south = bounds.latSouth,
            east = bounds.lonEast,
            west = bounds.lonWest,
        ),
        zoom = zoomLevelDouble.toFloat(),
    ) ?: return
    onChanged(viewport)
}

private const val INITIAL_LAYOUT_DELAY_MS = 350L
