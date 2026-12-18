package com.ecosoft.app.ui.capture

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoSecondaryButton
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.EcoTextField
import com.ecosoft.app.core.designsystem.component.SeveritySelector
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.core.designsystem.theme.streamFor
import com.ecosoft.app.domain.model.ReportCategory
import com.ecosoft.app.domain.model.ReportArea
import com.ecosoft.app.domain.model.GeoPoint
import com.ecosoft.app.ui.map.ReportPlace
import com.ecosoft.app.ui.map.ReportPlacePreview
import com.ecosoft.app.ui.map.rememberReportPlace
import java.io.File

/**
 * Confirmar reporte (D4-T3..T7). The CTA is pinned at the bottom; everything
 * above scrolls. Errors stay inline or in the snackbar, never a dialog.
 */
@Composable
fun ConfirmReportScreen(
    onBack: () -> Unit,
    onRetake: () -> Unit,
    onCreated: (com.ecosoft.app.domain.model.CreatedReport) -> Unit,
    onQueued: () -> Unit,
    onSavedLocal: () -> Unit,
    guest: Boolean,
    viewModel: ConfirmReportViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    var pickerTarget by rememberSaveable { mutableStateOf<LocationTarget?>(null) }
    var gpsTarget by rememberSaveable { mutableStateOf(LocationTarget.POINT) }
    var showingRecycling by rememberSaveable { mutableStateOf(false) }
    var extentError by rememberSaveable { mutableStateOf(false) }
    var pickingCategory by rememberSaveable { mutableStateOf(false) }
    var locationPermissionRequested by rememberSaveable { mutableStateOf(false) }
    var locationPermissionDenied by rememberSaveable { mutableStateOf(false) }
    val steps = ReportFormStep.entries
    var stepIndex by rememberSaveable { mutableStateOf(0) }
    val step = steps[stepIndex]
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        locationPermissionDenied = !grants.values.any { it }
        if (!locationPermissionDenied) viewModel.refreshLocation(gpsTarget)
    }

    fun useGps(target: LocationTarget) {
        gpsTarget = target
        if (hasLocationPermission()) {
            viewModel.refreshLocation(target)
            return
        }
        locationPermissionRequested = true
        locationPermissionLauncher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
        )
    }

    LaunchedEffect(state.draft?.clientUuid, step) {
        if (step == ReportFormStep.LOCATION && state.draft?.area == ReportArea.POINT &&
            !state.hasLocation && !hasLocationPermission() && !locationPermissionRequested) {
            useGps(LocationTarget.POINT)
        }
    }

    LaunchedEffect(state.formError) {
        state.formError?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissError()
        }
    }

    val draft = state.draft
    val isSegment = draft?.area?.let { it != ReportArea.POINT } == true
    val reference = draft?.let { d ->
        d.latitude?.let { lat -> d.longitude?.let { lng -> GeoPoint(lat, lng, d.accuracyM, 0) } }
    }
    val start = reference?.takeUnless { draft?.area == ReportArea.SEGMENT_NEEDS_START }
    val end = draft?.extentEnd
    val startPlace = rememberReportPlace(start)
    val endPlace = rememberReportPlace(end)
    val categories = state.catalog?.categories.orEmpty()
    val category = state.selectedCategory
    val back: () -> Unit = { if (stepIndex > 0) stepIndex-- else onBack() }
    BackHandler(enabled = stepIndex > 0 && !state.sending, onBack = back)

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow).statusBarsPadding().imePadding()) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxWidth().padding(horizontal = EcoSpacing.page)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = back, enabled = !state.sending) {
                        Icon(EcoIcons.Back, contentDescription = "Volver")
                    }
                    Text("Nuevo reporte", style = EcoType.headlineLg)
                }
                ReportFormProgress(stepIndex) { target -> if (!state.sending) stepIndex = target }
            }
        }

        Crossfade(
            targetState = step,
            animationSpec = tween(160),
            label = "Paso del reporte",
            modifier = Modifier.weight(1f),
        ) { page ->
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = EcoSpacing.page, vertical = EcoSpacing.md),
                verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
            ) {
                if (draft == null) {
                    Text(if (state.loading) "Preparando tu reporte…" else "No encontramos el borrador.", style = EcoType.bodyMd)
                } else when (page) {
                    ReportFormStep.WASTE -> {
                        PhotoSection(draft.thumbPath ?: draft.imagePath, onRetake)
                        SectionTitle("¿Qué residuo encontraste?")
                        when {
                            state.catalogError != null -> CatalogError(state.catalogError.orEmpty(), viewModel::retryCatalog)
                            categories.isEmpty() -> Text("Cargando tipos de residuo…", style = EcoType.bodyMd)
                            else -> {
                                WasteChoices(categories, category, viewModel::selectCategory) { pickingCategory = true }
                                val suggestion = state.suggestions.firstOrNull()?.let { guess ->
                                    categories.firstOrNull { it.slug == guess.categorySlug }
                                }
                                if (category == null && suggestion != null) {
                                    Surface(shape = EcoShape.md, color = MaterialTheme.colorScheme.secondaryContainer) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(EcoSpacing.md),
                                            horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(EcoIcons.AutoAwesome, null, Modifier.size(20.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text("Sugerencia de la foto", style = EcoType.labelMd)
                                                Text(suggestion.name, style = EcoType.titleMd)
                                            }
                                            EcoTextAction("Usar", { viewModel.selectCategory(suggestion) })
                                        }
                                    }
                                }
                                category?.let { SafetyNote(it) }
                            }
                        }
                    }
                    ReportFormStep.LOCATION -> {
                        SectionTitle("¿Están en un punto o se extienden por la calle?")
                        AreaChoices(isSegment, viewModel::selectArea)
                        LocationSection(
                            isSegment = isSegment,
                            start = start,
                            end = end,
                            startPlace = startPlace,
                            endPlace = endPlace,
                            loading = state.locationLoading,
                            error = when {
                                locationPermissionDenied && start == null && !hasLocationPermission() ->
                                    "Puedes elegir el lugar en el mapa."
                                hasLocationPermission() -> state.locationError
                                else -> null
                            },
                            enabled = !state.sending,
                            onPick = { target ->
                                extentError = false
                                pickerTarget = target
                            },
                            onRefresh = ::useGps,
                        )
                        if (category?.stream?.code == "aprovechable" && start != null) {
                            EcoCard(modifier = Modifier.fillMaxWidth()) {
                                Text("Dónde reciclar", style = EcoType.titleMd)
                                Text("Si el material es tuyo y está limpio, consulta dónde llevarlo.", style = EcoType.bodySm)
                                EcoTextAction("Ver puntos de reciclaje", { showingRecycling = true })
                            }
                        }
                    }
                    ReportFormStep.REVIEW -> {
                        SectionTitle("Revisa tu reporte")
                        EcoCard(modifier = Modifier.fillMaxWidth()) {
                            ReviewRow("Residuo", category?.name ?: "Por elegir", EcoIcons.Info) { stepIndex = 0 }
                            ReviewRow(
                                if (isSegment) "Inicio del tramo" else "Ubicación",
                                startPlace.address ?: if (start != null) "Punto marcado en el mapa" else "Por elegir",
                                EcoIcons.Location,
                            ) { stepIndex = 1 }
                            if (isSegment) {
                                ReviewRow("Fin del tramo", endPlace.address ?: if (end != null) "Punto B marcado" else "Por elegir", EcoIcons.Map) {
                                    stepIndex = 1
                                }
                            }
                        }
                        SectionTitle("¿Qué tan grave parece?")
                        Text("Baja si es pequeña. Media si ocupa parte del paso. Alta si hay peligro inmediato o bloquea el paso.",
                            style = EcoType.bodyMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SeveritySelector(draft.severity, viewModel::selectSeverity, modifier = Modifier.fillMaxWidth())
                        EcoTextField(
                            value = draft.notes.orEmpty(),
                            onValueChange = viewModel::updateNotes,
                            label = "Observaciones (opcional)",
                            placeholder = "Por ejemplo, frente a la entrada del parque.",
                            singleLine = false,
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        SnackbarHost(hostState = snackbar)
        Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
            Column(
                Modifier.navigationBarsPadding().padding(horizontal = EcoSpacing.page, vertical = EcoSpacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                val advancing = stepIndex < steps.lastIndex
                val canAdvance = guest || when (step) {
                    ReportFormStep.WASTE -> category != null
                    ReportFormStep.LOCATION -> state.hasLocation
                    ReportFormStep.REVIEW -> false
                }
                if (guest && !advancing) {
                    Text(
                        "Puedes enviarlo desde Reportes guardados cuando inicies sesión.",
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = EcoSpacing.sm),
                    )
                }
                EcoPrimaryButton(
                    text = when {
                        advancing -> "Siguiente"
                        guest -> "Guardar en este celular"
                        state.sending -> "Guardando reporte…"
                        else -> "Enviar reporte"
                    },
                    onClick = {
                        when {
                            advancing -> stepIndex++
                            guest -> viewModel.saveLocal(onSavedLocal)
                            else -> viewModel.submit(onCreated, onQueued, onSavedLocal)
                        }
                    },
                    enabled = draft != null && !state.sending && when {
                        advancing -> canAdvance
                        guest -> true
                        else -> state.canSubmit && state.catalog != null
                    },
                    loading = state.sending,
                    fullWidth = true,
                )
                if (draft != null && !state.sending && (advancing || !guest)) {
                    EcoTextAction(if (guest) "Guardar en este celular" else "Guardar borrador", { viewModel.saveLocal(onSavedLocal) })
                }
            }
        }
    }

    if (showingRecycling && start != null && category != null) {
        RecyclingPointsDialog(origin = start, category = category, guest = guest, onDismiss = { showingRecycling = false })
    }
    pickerTarget?.let { target ->
        val initial = if (target == LocationTarget.END) end ?: start else reference ?: state.location
        ReportLocationPicker(
            latitude = initial?.latitude,
            longitude = initial?.longitude,
            markingStart = target == LocationTarget.START,
            startOfExtent = start.takeIf { target == LocationTarget.END },
            error = if (extentError) "Marca el final a entre 5 metros y 2 kilómetros del inicio." else null,
            onDismiss = { pickerTarget = null },
            onConfirm = { latitude, longitude ->
                extentError = !viewModel.selectLocation(latitude, longitude, target)
                if (!extentError) pickerTarget = null
            },
        )
    }
    if (pickingCategory) {
        WasteCategorySheet(categories, category?.id, onDismiss = { pickingCategory = false }, onSelect = {
            viewModel.selectCategory(it)
            pickingCategory = false
        })
    }
}

@Composable
private fun PhotoSection(path: String?, onChange: () -> Unit) {
    val file = path?.let(::File)
    val bitmap = remember(path) {
        file?.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath) }
    }
    Box(modifier = Modifier.fillMaxWidth()) {
        Surface(
            shape = EcoShape.xl,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp),
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Foto del reporte",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        EcoIcons.Photo,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        Surface(
            onClick = onChange,
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(EcoSpacing.sm)
                .heightIn(min = 40.dp),
        ) {
            Text(
                text = "Cambiar foto",
                style = EcoType.labelMd,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = EcoSpacing.md, vertical = EcoSpacing.sm),
            )
        }
    }
}

@Composable
private fun CatalogError(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = EcoSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = message,
            style = EcoType.bodyMd,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(EcoSpacing.sm))
        com.ecosoft.app.core.designsystem.component.EcoSecondaryButton(
            text = "Reintentar",
            onClick = onRetry,
        )
    }
}

@Composable
private fun SafetyNote(category: ReportCategory) {
    if (category.stream.code == "peligroso") {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
            shape = EcoShape.md,
        ) {
            Column(Modifier.fillMaxWidth().padding(EcoSpacing.md)) {
                Text("Posible residuo peligroso", style = EcoType.titleMd)
                Text("Mantén distancia y evita tocar, mover o abrir el residuo.", style = EcoType.bodySm)
            }
        }
    } else if (category.requiresHandlingNote) {
        EcoCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                category.handlingNote.orEmpty()
                    .replace("punto RAEE autorizado", "punto autorizado para aparatos eléctricos y electrónicos"),
                style = EcoType.bodySm,
            )
        }
    }
}

private enum class ReportFormStep(val label: String, val icon: ImageVector) {
    WASTE("Residuo", EcoIcons.Photo),
    LOCATION("Ubicación", EcoIcons.Location),
    REVIEW("Revisar", EcoIcons.Check),
}

@Composable
private fun ReportFormProgress(currentIndex: Int, onBackTo: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(bottom = EcoSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
    ) {
        ReportFormStep.entries.forEachIndexed { index, step ->
            val active = index == currentIndex
            val background = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
            Surface(
                color = background,
                shape = EcoShape.md,
                modifier = Modifier.weight(1f).clip(EcoShape.md)
                    .selectable(selected = active, enabled = index <= currentIndex, role = Role.Tab) { onBackTo(index) },
            ) {
                Column(
                    Modifier.padding(vertical = EcoSpacing.sm, horizontal = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
                ) {
                    Icon(
                        if (index < currentIndex) EcoIcons.CheckCircle else step.icon,
                        contentDescription = null,
                        tint = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(step.label, style = EcoType.labelMd, textAlign = TextAlign.Center)
                }
            }
        }
    }
}

@Composable
private fun WasteChoices(
    categories: List<ReportCategory>,
    selected: ReportCategory?,
    onSelect: (ReportCategory) -> Unit,
    onMore: () -> Unit,
) {
    val quickSlugs = listOf("plasticos", "papel", "organicos", "pilas-baterias")
    quickSlugs.mapNotNull { slug ->
        categories.firstOrNull { it.slug == slug }
            ?: categories.firstOrNull { slug == "pilas-baterias" && it.slug == "peligrosos" }
    }.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm)) {
            row.forEach { category ->
                val isSelected = selected?.id == category.id
                val palette = EcoTheme.colors.streamFor(category.stream.colorToken)
                Surface(
                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surface,
                    shape = EcoShape.md,
                    modifier = Modifier.weight(1f).heightIn(min = 90.dp)
                        .border(1.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, EcoShape.md)
                        .clip(EcoShape.md).selectable(selected = isSelected, role = Role.RadioButton) { onSelect(category) },
                ) {
                    Column(
                        Modifier.padding(EcoSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp).background(palette.container, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            val icon = when (category.slug) {
                                "plasticos" -> EcoIcons.Bottle
                                "papel" -> EcoIcons.Paper
                                else -> wasteCategoryIcon(category.iconKey)
                            }
                            Icon(icon, null, tint = palette.onContainer, modifier = Modifier.size(20.dp))
                        }
                        Text(
                            when (category.slug) {
                                "plasticos" -> "Plásticos"
                                "peligrosos" -> "Peligrosos"
                                else -> category.name
                            },
                            style = EcoType.titleMd,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    EcoSecondaryButton(
        text = if (selected != null && selected.slug !in quickSlugs && selected.slug != "peligrosos") "${selected.name} · Cambiar" else "Ver todos los materiales",
        icon = EcoIcons.Filter, onClick = onMore, fullWidth = true,
    )
}

@Composable
private fun AreaChoices(isSegment: Boolean, onSelect: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm)) {
        listOf(false, true).forEach { segment ->
            val selected = isSegment == segment
            Surface(
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                shape = EcoShape.md,
                modifier = Modifier.weight(1f).clip(EcoShape.md)
                    .selectable(selected, role = Role.RadioButton) { onSelect(segment) },
            ) {
                Column(
                    Modifier.padding(EcoSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs),
                ) {
                    Icon(if (segment) EcoIcons.Map else EcoIcons.Location, contentDescription = null)
                    Text(if (segment) "Un tramo de calle" else "Un solo punto", style = EcoType.titleMd)
                    Text(
                        if (segment) "Se extienden por la calle." else "Están en un mismo lugar.",
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun LocationSection(
    isSegment: Boolean,
    start: GeoPoint?,
    end: GeoPoint?,
    startPlace: ReportPlace,
    endPlace: ReportPlace,
    loading: Boolean,
    error: String?,
    enabled: Boolean,
    onPick: (LocationTarget) -> Unit,
    onRefresh: (LocationTarget) -> Unit,
) {
    EcoCard(modifier = Modifier.fillMaxWidth()) {
        if (start != null) {
            ReportPlacePreview(start, end, Modifier.fillMaxWidth().height(156.dp))
            LocationLine(if (isSegment) "A · Inicio del tramo" else "Dirección seleccionada", startPlace)
            startPlace.municipality?.let { Text(it, style = EcoType.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (loading) Text("Buscando tu ubicación…", style = EcoType.bodyMd)
        error?.let { Text(it, style = EcoType.bodySm, color = MaterialTheme.colorScheme.error) }
        if (isSegment) {
            if (start == null) {
                Text("Marca dónde empieza y dónde termina la acumulación.", style = EcoType.bodyMd)
            }
            EcoSecondaryButton(
                text = if (start == null) "Marcar inicio del tramo" else "Cambiar inicio del tramo",
                onClick = { onPick(LocationTarget.START) }, enabled = enabled, fullWidth = true, icon = EcoIcons.Map,
            )
            EcoTextAction("Usar mi ubicación como inicio", { onRefresh(LocationTarget.START) }, enabled = enabled && !loading)
            if (start != null) {
                if (end != null) {
                    LocationLine("B · Fin del tramo", endPlace)
                    Text("La franja del mapa muestra el tramo aproximado.", style = EcoType.bodySm)
                }
                EcoSecondaryButton(
                    text = if (end == null) "Marcar fin del tramo" else "Cambiar fin del tramo",
                    onClick = { onPick(LocationTarget.END) }, enabled = enabled, fullWidth = true, icon = EcoIcons.Map,
                )
                EcoTextAction("Usar mi ubicación como fin", { onRefresh(LocationTarget.END) }, enabled = enabled && !loading)
            } else {
                Text("Después podrás marcar el fin con el inicio visible en el mapa.", style = EcoType.bodySm)
            }
        } else {
            EcoSecondaryButton(
                text = if (start == null) "Marcar punto en el mapa" else "Cambiar punto en el mapa",
                onClick = { onPick(LocationTarget.POINT) }, enabled = enabled, fullWidth = true, icon = EcoIcons.Map,
            )
            EcoTextAction("Usar mi ubicación", { onRefresh(LocationTarget.POINT) }, enabled = enabled && !loading)
        }
    }
}

@Composable
private fun LocationLine(label: String, place: ReportPlace) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = EcoType.labelMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            place.address ?: if (place.loading) "Buscando la dirección…" else "Punto confirmado en el mapa",
            style = EcoType.titleMd,
        )
    }
}

@Composable
private fun ReviewRow(label: String, value: String, icon: ImageVector, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(EcoShape.sm).clickable(onClickLabel = "Cambiar $label", onClick = onEdit)
            .padding(vertical = EcoSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(label, style = EcoType.labelMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = EcoType.titleMd)
        }
        Icon(EcoIcons.ChevronRight, contentDescription = null)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = EcoType.titleMd,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = EcoSpacing.xs),
    )
}

internal fun wasteCategoryIcon(key: String): ImageVector = when (key) {
    "warning" -> EcoIcons.Warning
    "devices" -> EcoIcons.Info
    "construction" -> EcoIcons.Warning
    "chair" -> EcoIcons.Home
    "sanitizer" -> EcoIcons.Warning
    "compost" -> EcoIcons.Organic
    "delete_sweep" -> EcoIcons.Delete
    "recycling" -> EcoIcons.CheckCircle
    "glass" -> EcoIcons.Info
    "hardware" -> EcoIcons.Filter
    "dry_cleaning" -> EcoIcons.Filter
    "description" -> EcoIcons.Paper
    else -> EcoIcons.Info
}
