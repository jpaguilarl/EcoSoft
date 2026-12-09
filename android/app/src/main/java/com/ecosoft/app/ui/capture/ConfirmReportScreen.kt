package com.ecosoft.app.ui.capture

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoSecondaryButton
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.EcoTextField
import com.ecosoft.app.core.designsystem.component.FilterPill
import com.ecosoft.app.core.designsystem.component.SeveritySelector
import com.ecosoft.app.core.designsystem.component.StepIndicator
import com.ecosoft.app.core.designsystem.component.StreamBadge
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.core.designsystem.theme.streamFor
import com.ecosoft.app.domain.capture.CaptureDraftValidator
import com.ecosoft.app.domain.model.CategorySuggestion
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportCategory
import com.ecosoft.app.domain.model.StreamInfo
import java.io.File

/**
 * Confirmar reporte (D4-T3..T7). The CTA is pinned at the bottom; everything
 * above scrolls. Errors stay inline or in the snackbar, never a dialog.
 */
@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun ConfirmReportScreen(
    onBack: () -> Unit,
    onRetake: () -> Unit,
    onCreated: (com.ecosoft.app.domain.model.CreatedReport) -> Unit,
    onQueued: () -> Unit,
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

    var pickingLocation by rememberSaveable { mutableStateOf(false) }
    var pickingCategory by rememberSaveable { mutableStateOf(false) }
    var locationPermissionRequested by rememberSaveable { mutableStateOf(false) }
    var locationPermissionDenied by rememberSaveable { mutableStateOf(false) }
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        locationPermissionDenied = !grants.values.any { it }
        if (!locationPermissionDenied) viewModel.refreshLocation()
    }

    fun requestLocation() {
        locationPermissionRequested = true
        locationPermissionLauncher.launch(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
        )
    }

    LaunchedEffect(state.draft?.clientUuid) {
        if (state.draft != null && !state.hasLocation && !hasLocationPermission() && !locationPermissionRequested) {
            requestLocation()
        }
    }

    LaunchedEffect(state.formError) {
        state.formError?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissError()
        }
    }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = EcoSpacing.page)
                .padding(top = EcoSpacing.sm, bottom = EcoSpacing.page),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(
                        EcoIcons.Back,
                        contentDescription = "Volver",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(modifier = Modifier.padding(start = EcoSpacing.sm)) {
                    StepIndicator(currentStep = 2, totalSteps = 2)
                    Text(
                        text = "Nuevo reporte",
                        style = EcoType.headlineMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            PhotoSection(
                path = state.draft?.thumbPath ?: state.draft?.imagePath,
                onChange = onRetake,
            )

            if (state.draft != null) {
                SectionTitle("Tipo de residuo")
                val categories = state.catalog?.categories.orEmpty()
                when {
                    state.catalogError != null -> CatalogError(
                        message = state.catalogError.orEmpty(),
                        onRetry = viewModel::retryCatalog,
                    )
                    categories.isEmpty() -> Text("Cargando tipos de residuos…", style = EcoType.bodySm)
                    else -> {
                        EcoSecondaryButton(
                            text = state.selectedCategory?.let { "Cambiar tipo · ${it.name}" } ?: "Elegir tipo de residuo",
                            enabled = !state.sending,
                            fullWidth = true,
                            onClick = { pickingCategory = true },
                        )
                        com.ecosoft.app.ui.common.ReportAssistant(
                            category = state.selectedCategory?.name,
                            categories = categories,
                            onChooseCategory = viewModel::selectCategory,
                        )
                        SuggestionCard(
                            labels = state.labels,
                            suggestions = state.suggestions,
                            categories = categories,
                            labeling = state.labeling,
                            selectedId = state.draft?.categoryId,
                            onUse = viewModel::selectCategory,
                        )
                        state.selectedCategory?.let { StreamSection(it) }
                    }
                }
            }

            if (state.draft != null) {
                LocationSection(
                    selected = state.hasLocation,
                    accuracyM = state.draft?.accuracyM,
                    loading = state.locationLoading,
                    error = when {
                        locationPermissionDenied && !state.hasLocation && !hasLocationPermission() ->
                            "El permiso de ubicación está desactivado. Puedes marcar el punto en el mapa."
                        hasLocationPermission() -> state.locationError
                        else -> null
                    },
                    enabled = !state.sending,
                    onPick = { pickingLocation = true },
                    onRefresh = {
                        if (hasLocationPermission()) {
                            viewModel.refreshLocation()
                        } else {
                            requestLocation()
                        }
                    },
                )
                if (state.hasLocation) {
                    state.draft?.let {
                        Text(
                            text = "Coordenadas ${"%.6f".format(it.latitude)} · ${"%.6f".format(it.longitude)}",
                            style = EcoType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (state.draft != null) {
                SectionTitle("Severidad")
                state.selectedCategory?.let { category ->
                    Text(
                        text = "Sugerencia para este residuo: ${category.defaultSeverity.label}. Ajusta según lo que veas.",
                        style = EcoType.labelMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = "¿Qué tanto residuo hay y qué tan urgente es?",
                    style = EcoType.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SeveritySelector(
                    selected = state.draft?.severity ?: com.ecosoft.app.domain.model.Severity.LOW,
                    onSelect = viewModel::selectSeverity,
                    modifier = Modifier.fillMaxWidth(),
                )

                SectionTitle("Observaciones (opcional)")
                EcoTextField(
                    value = state.draft?.notes.orEmpty(),
                    onValueChange = viewModel::updateNotes,
                    label = "Describe lo que ves",
                    placeholder = "Frente al parque, lleva tres días.",
                    singleLine = false,
                    minLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "${state.draft?.notes?.length ?: 0}/${CaptureDraftValidator.MAX_NOTES}",
                    style = EcoType.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.End),
                )
            }
        }

        SnackbarHost(hostState = snackbar)

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp,
        ) {
            Column(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(EcoSpacing.page),
            ) {
                val requirement = when {
                    state.sending || state.loading || state.draft == null -> null
                    !state.hasLocation -> "Marca el lugar del reporte para continuar"
                    state.catalogError != null -> "Vuelve a cargar los tipos de residuos"
                    state.catalog != null && state.draft?.categoryId == null -> "Elige el tipo de residuo"
                    else -> null
                }
                if (requirement != null) {
                    Text(
                        text = requirement,
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = EcoSpacing.sm),
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                EcoPrimaryButton(
                    text = if (state.sending) "Enviando reporte…" else "Enviar reporte",
                    onClick = { viewModel.submit(onCreated = onCreated, onQueued = onQueued) },
                    enabled = state.canSubmit && state.catalog != null,
                    loading = state.sending,
                    fullWidth = true,
                    emphasized = true,
                )
            }
        }

    }

    if (pickingLocation) {
        ReportLocationPicker(
            latitude = state.draft?.latitude,
            longitude = state.draft?.longitude,
            onDismiss = { pickingLocation = false },
            onConfirm = { latitude, longitude ->
                viewModel.selectLocation(latitude, longitude)
                pickingLocation = false
            },
        )
    }
    if (pickingCategory) {
        ModalBottomSheet(
            onDismissRequest = { pickingCategory = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 540.dp).verticalScroll(rememberScrollState())
                    .padding(horizontal = EcoSpacing.page, vertical = EcoSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
            ) {
                CategorySelector(state.catalog?.categories.orEmpty(), state.draft?.categoryId) {
                    viewModel.selectCategory(it)
                    pickingCategory = false
                }
            }
        }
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
                .height(200.dp),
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
private fun SuggestionCard(
    labels: List<com.ecosoft.app.domain.model.DetectedLabel>,
    suggestions: List<CategorySuggestion>,
    categories: List<ReportCategory>,
    labeling: Boolean,
    selectedId: Int?,
    onUse: (ReportCategory) -> Unit,
) {
    val top = suggestions.firstOrNull()?.let { suggestion ->
        categories.firstOrNull { it.slug == suggestion.categorySlug }
    }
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
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(EcoSpacing.sm))
                Text(
                    text = "Sugerencia IA",
                    style = EcoType.titleMd,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Spacer(Modifier.height(EcoSpacing.xs))
            when {
                labeling -> Text(
                    text = "Analizando la foto en tu dispositivo…",
                    style = EcoType.bodySm,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                labels.isEmpty() -> Text(
                    text = "No pudimos sugerir una categoría. Elígela manualmente.",
                    style = EcoType.bodySm,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
                        labels.take(3).forEach { label ->
                            FilterPill(
                                label = "${label.text} ${(label.confidence * 100).toInt()}%",
                                selected = false,
                                onClick = {},
                            )
                        }
                    }
                    if (top != null) {
                        Spacer(Modifier.height(EcoSpacing.sm))
                        Text(
                            text = "Parece ${top.name.lowercase()}",
                            style = EcoType.bodyMd,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        if (selectedId != top.id) {
                            Spacer(Modifier.height(EcoSpacing.xs))
                            Surface(
                                onClick = { onUse(top) },
                                shape = EcoShape.full,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.heightIn(min = 40.dp),
                            ) {
                                Text(
                                    text = "Usar esta categoría",
                                    style = EcoType.labelLg,
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    modifier = Modifier.padding(
                                        horizontal = EcoSpacing.md,
                                        vertical = EcoSpacing.sm,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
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
private fun CategorySelector(
    categories: List<ReportCategory>,
    selectedId: Int?,
    onSelect: (ReportCategory) -> Unit,
) {
    SectionTitle("Tipo de residuo")
    val grouped = categories.groupBy { it.stream.code }
    val streamOrder = listOf("peligroso", "especial", "organico", "aprovechable", "no_aprovechable")
    (streamOrder + grouped.keys).distinct().forEach { code ->
        val group = grouped[code].orEmpty()
        if (group.isEmpty()) return@forEach
        Text(
            text = group.first().stream.name,
            style = EcoType.labelMd,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = EcoSpacing.xs),
        )
        group.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
            ) {
                row.forEach { category ->
                    CategoryOption(
                        category = category,
                        selected = category.id == selectedId,
                        onClick = { onSelect(category) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CategoryOption(
    category: ReportCategory,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val streamColors = EcoTheme.colors.streamFor(category.stream.colorToken)
    Surface(
        shape = EcoShape.md,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = modifier
            .heightIn(min = 64.dp)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = EcoShape.md,
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(EcoSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .clip(EcoShape.full)
                        .background(streamColors.color),
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = iconFor(category.iconKey),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = category.name,
                    style = EcoType.labelMd,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "Prioridad ${category.referencePriority.label.lowercase()}",
                style = EcoType.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun StreamSection(category: ReportCategory) {
    Column(verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
        StreamBadge(stream = streamEnumFor(category.stream.code))
        Text(
            text = "Corriente: ${category.stream.name} · ${category.stream.color}",
            style = EcoType.bodySm,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (category.examples.isNotEmpty()) {
            Text(
                text = category.examples.take(3).joinToString(" · "),
                style = EcoType.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (category.requiresHandlingNote) {
            Surface(
                color = if (category.stream.code == "peligroso") {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                shape = EcoShape.md,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(EcoSpacing.md),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        EcoIcons.Warning,
                        contentDescription = "Manejo especial",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(EcoSpacing.sm))
                    Text(
                        text = category.handlingNote.orEmpty()
                            .replace("punto RAEE autorizado", "punto de recolección autorizado para aparatos eléctricos y electrónicos"),
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun LocationSection(
    selected: Boolean,
    accuracyM: Float?,
    loading: Boolean,
    error: String?,
    enabled: Boolean,
    onPick: () -> Unit,
    onRefresh: () -> Unit,
) {
    SectionTitle("Lugar del reporte")
    EcoCard {
        Column(verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm)) {
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(EcoSpacing.md),
            ) {
                Icon(
                    if (selected) EcoIcons.CheckCircle else EcoIcons.Location,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = when {
                            !selected -> "¿Dónde están los residuos?"
                            accuracyM == null -> "Punto marcado en el mapa"
                            accuracyM > 50f -> "Ubicación aproximada del GPS"
                            else -> "Ubicación del GPS"
                        },
                        style = EcoType.titleMd,
                    )
                    Text(
                        text = when {
                            loading -> "Buscando tu ubicación…"
                            error != null -> error
                            accuracyM != null -> "Margen de error: ±${accuracyM.toInt()} m. Puedes ajustar el pin."
                            selected -> "Este punto se enviará con la foto."
                            else -> "Marca el punto en el mapa o usa la ubicación de tu teléfono."
                        },
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            EcoSecondaryButton(
                text = if (selected) "Ajustar punto en el mapa" else "Marcar en el mapa",
                onClick = onPick,
                enabled = enabled,
                fullWidth = true,
                icon = EcoIcons.Map,
            )
            EcoTextAction(
                text = "Usar mi ubicación",
                onClick = onRefresh,
                enabled = enabled && !loading,
                modifier = Modifier.align(Alignment.CenterHorizontally),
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
        modifier = Modifier.padding(top = EcoSpacing.xs),
    )
}

private fun iconFor(key: String): ImageVector = when (key) {
    "warning" -> EcoIcons.Warning
    "devices" -> EcoIcons.Info
    "construction" -> EcoIcons.Warning
    "chair" -> EcoIcons.Home
    "sanitizer" -> EcoIcons.Warning
    "compost" -> EcoIcons.CheckCircle
    "delete_sweep" -> EcoIcons.Delete
    "recycling" -> EcoIcons.CheckCircle
    "glass" -> EcoIcons.Info
    "hardware" -> EcoIcons.Filter
    "dry_cleaning" -> EcoIcons.Filter
    "description" -> EcoIcons.Info
    else -> EcoIcons.Info
}

private fun streamEnumFor(code: String): com.ecosoft.app.domain.model.WasteStream = when (code) {
    "aprovechable" -> com.ecosoft.app.domain.model.WasteStream.APROVECHABLE
    "no_aprovechable" -> com.ecosoft.app.domain.model.WasteStream.NO_APROVECHABLE
    "organico" -> com.ecosoft.app.domain.model.WasteStream.ORGANICO
    "peligroso" -> com.ecosoft.app.domain.model.WasteStream.PELIGROSO
    else -> com.ecosoft.app.domain.model.WasteStream.ESPECIAL
}
