package com.ecosoft.app.ui.municipal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoSecondaryButton
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.EcoTopBar
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.core.network.dto.LocationDto
import com.ecosoft.app.core.network.dto.MunicipalDistrict
import com.ecosoft.app.domain.model.GeoPoint
import com.ecosoft.app.ui.capture.ReportLocationPicker
import com.ecosoft.app.ui.capture.WasteCategorySheet
import com.ecosoft.app.ui.map.rememberReportPlace

@Composable
internal fun MunicipalTerritoryScreen(
    onBack: () -> Unit,
    onZones: (MunicipalDistrict) -> Unit,
    viewModel: MunicipalTerritoryViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val district = state.district
    val form = state.form
    var changeDistrict by rememberSaveable { mutableStateOf(false) }
    if (form != null && district != null) {
        RecyclingEditor(state, district, form, viewModel)
        return
    }

    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            EcoTopBar("Gestión territorial", navigationIcon = EcoIcons.Back, onNavigationClick = onBack)
            LazyColumn(
                contentPadding = PaddingValues(EcoSpacing.page),
                verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
            ) {
                if (district != null) {
                    item {
                        Text(district.municipality, style = EcoType.headlineLg)
                        Text(district.district + " · " + district.province, style = EcoType.bodyMd)
                    }
                    if (state.districts.size > 1) item {
                        EcoSecondaryButton("Cambiar distrito", { changeDistrict = true }, fullWidth = true)
                    }
                    item {
                        EcoSecondaryButton(
                            "Administrar zonas sensibles",
                            { onZones(district) },
                            fullWidth = true,
                        )
                    }
                    item {
                        Text("Lugares de reciclaje", style = EcoType.headlineMd)
                        EcoPrimaryButton(
                            "Añadir lugar",
                            { viewModel.openForm() },
                            enabled = !state.loading && state.categories.isNotEmpty(),
                            fullWidth = true,
                            modifier = Modifier.padding(top = EcoSpacing.sm),
                        )
                    }
                }
                if (state.loading) item { Text("Cargando datos del distrito…", style = EcoType.bodyMd) }
                state.error?.let { error ->
                    item {
                        Text(error, color = MaterialTheme.colorScheme.error, style = EcoType.bodyMd)
                        EcoTextAction("Reintentar", { viewModel.reload() })
                    }
                }
                if (!state.loading && state.error == null && state.points.isEmpty()) item {
                    Text("Aún no hay lugares registrados en este distrito.", style = EcoType.bodyMd)
                }
                items(state.points, key = { it.id }) { point ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = EcoShape.md,
                        modifier = Modifier.fillMaxWidth().clickable { viewModel.openForm(point) },
                    ) {
                        Column(Modifier.padding(EcoSpacing.md)) {
                            Text(point.name, style = EcoType.titleMd)
                            point.address?.takeIf { it.isNotBlank() }?.let { Text(it, style = EcoType.bodyMd) }
                            point.schedule?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = EcoType.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }

    if (changeDistrict) {
        AlertDialog(
            onDismissRequest = { changeDistrict = false },
            title = { Text("Seleccionar distrito", style = EcoType.headlineMd) },
            text = {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(state.districts, key = { it.code }) { option ->
                        Column(
                            Modifier.fillMaxWidth().clickable {
                                changeDistrict = false
                                viewModel.reload(option)
                            }.padding(vertical = EcoSpacing.sm),
                        ) {
                            Text(option.district, style = EcoType.titleMd)
                            Text(option.province, style = EcoType.bodyMd)
                        }
                    }
                }
            },
            confirmButton = { EcoTextAction("Cerrar", { changeDistrict = false }) },
        )
    }
}

@Composable
private fun RecyclingEditor(
    state: TerritoryState,
    district: MunicipalDistrict,
    form: RecyclingPointForm,
    viewModel: MunicipalTerritoryViewModel,
) {
    var pickingLocation by rememberSaveable { mutableStateOf(false) }
    var pickingMaterial by rememberSaveable { mutableStateOf(false) }
    val location = form.location
    val place = rememberReportPlace(location?.let { GeoPoint(it.latitude, it.longitude, null, 0) })
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            EcoTopBar(
                if (state.pointId == null) "Añadir lugar de reciclaje" else "Editar lugar de reciclaje",
                navigationIcon = EcoIcons.Back,
                onNavigationClick = viewModel::closeForm,
            )
            LazyColumn(
                contentPadding = PaddingValues(EcoSpacing.page),
                verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
            ) {
                item {
                    Text(district.municipality, style = EcoType.titleMd)
                    OutlinedTextField(
                        form.name,
                        { value -> viewModel.change { it.copy(name = value.take(80)) } },
                        label = { Text("Nombre del lugar") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    EcoSecondaryButton(
                        if (location == null) "Marcar ubicación" else "Ajustar ubicación",
                        { pickingLocation = true },
                        fullWidth = true,
                    )
                    place.address?.let { Text(it, style = EcoType.bodyMd) }
                    OutlinedTextField(
                        form.address,
                        { value -> viewModel.change { it.copy(address = value.take(200)) } },
                        label = { Text("Dirección o referencia") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        form.schedule,
                        { value -> viewModel.change { it.copy(schedule = value.take(200)) } },
                        label = { Text("Horario o indicaciones") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Text("Materiales que recibe", style = EcoType.headlineMd)
                    state.categories.filter { it.id in form.acceptedCategoryIds }.forEach { category ->
                        EcoTextAction(category.name + " · Quitar", {
                            viewModel.change { it.copy(acceptedCategoryIds = it.acceptedCategoryIds - category.id) }
                        })
                    }
                    EcoSecondaryButton("Añadir material", { pickingMaterial = true }, fullWidth = true)
                }
                state.error?.let { error ->
                    item { Text(error, color = MaterialTheme.colorScheme.error, style = EcoType.bodyMd) }
                }
                item {
                    EcoPrimaryButton(
                        if (state.saving) "Guardando…" else "Guardar lugar",
                        viewModel::save,
                        enabled = form.isValid && !state.saving,
                        fullWidth = true,
                    )
                }
            }
        }
    }
    if (pickingLocation) {
        ReportLocationPicker(
            latitude = location?.latitude ?: district.latitude,
            longitude = location?.longitude ?: district.longitude,
            onDismiss = { pickingLocation = false },
            onConfirm = { lat, lng ->
                viewModel.change { it.copy(location = LocationDto(lat, lng)) }
                pickingLocation = false
            },
            pointTitle = "Marca el lugar de reciclaje",
            pointDescription = "Mueve el mapa hasta ubicar la entrada del lugar de reciclaje.",
        )
    }
    if (pickingMaterial) {
        WasteCategorySheet(
            categories = state.categories.filterNot { it.id in form.acceptedCategoryIds },
            selectedId = null,
            onDismiss = { pickingMaterial = false },
            onSelect = { category ->
                viewModel.change { it.copy(acceptedCategoryIds = it.acceptedCategoryIds + category.id) }
                pickingMaterial = false
            },
        )
    }
}
