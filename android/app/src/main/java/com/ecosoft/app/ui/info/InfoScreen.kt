package com.ecosoft.app.ui.info

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.EcoTopBar
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.core.designsystem.theme.streamFor
import com.ecosoft.app.domain.model.SensitiveZone
import com.ecosoft.app.domain.model.WasteStream

/** How EcoSoft works: one place for priority, waste, zones, lifecycle and privacy. */
@Composable
fun InfoScreen(
    onBack: () -> Unit,
    onOpenCategories: () -> Unit,
    initialSection: String? = null,
) {
    var expanded by rememberSaveable { mutableStateOf<String?>(initialSection ?: SECTION_PRIORITY) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        EcoTopBar(
            title = "Cómo funciona EcoSoft",
            navigationIcon = EcoIcons.Back,
            onNavigationClick = onBack,
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = EcoSpacing.page),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
        ) {
            Paragraph(
                "EcoSoft ayuda a reportar acumulaciones en espacios públicos y a orientar la atención municipal para reducir la exposición a residuos. Da especial importancia a los riesgos cerca de escuelas, centros de salud y cuerpos de agua.",
            )
            InfoSection(
                icon = EcoIcons.Warning,
                title = "Cómo se calcula la prioridad",
                expanded = expanded == SECTION_PRIORITY,
                onToggle = { expanded = toggle(expanded, SECTION_PRIORITY) },
            ) {
                PriorityContent()
            }

            InfoSection(
                icon = EcoIcons.Filter,
                title = "Residuos y colores",
                expanded = expanded == SECTION_WASTE,
                onToggle = { expanded = toggle(expanded, SECTION_WASTE) },
            ) {
                WasteContent(onOpenCategories = onOpenCategories)
            }

            InfoSection(
                icon = EcoIcons.Location,
                title = "Zonas sensibles",
                expanded = expanded == SECTION_ZONES,
                onToggle = { expanded = toggle(expanded, SECTION_ZONES) },
            ) {
                ZonesContent()
            }

            InfoSection(
                icon = EcoIcons.Map,
                title = "Lugares de reciclaje",
                expanded = expanded == "recycling",
                onToggle = { expanded = toggle(expanded, "recycling") },
            ) {
                Paragraph("Activa Reciclaje en el mapa para ver los lugares registrados. Al preparar un reporte de material aprovechable puedes consultar los lugares cercanos que aceptan ese material.")
                Paragraph("Revisa los materiales admitidos y las indicaciones antes de ir. El personal municipal autorizado puede actualizar estos datos.")
            }

            InfoSection(
                icon = EcoIcons.Schedule,
                title = "Ciclo del reporte",
                expanded = expanded == SECTION_LIFECYCLE,
                onToggle = { expanded = toggle(expanded, SECTION_LIFECYCLE) },
            ) {
                LifecycleContent()
            }

            InfoSection(
                icon = EcoIcons.Info,
                title = "Privacidad y datos",
                expanded = expanded == SECTION_PRIVACY,
                onToggle = { expanded = toggle(expanded, SECTION_PRIVACY) },
            ) {
                PrivacyContent()
            }

            Spacer(Modifier.height(EcoSpacing.lg))
        }
    }
}

private const val SECTION_PRIORITY = "priority"
private const val SECTION_WASTE = "waste"
private const val SECTION_ZONES = "zones"
private const val SECTION_LIFECYCLE = "lifecycle"
private const val SECTION_PRIVACY = "privacy"

private fun toggle(current: String?, section: String): String? =
    if (current == section) null else section

@Composable
private fun InfoSection(
    icon: ImageVector,
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    EcoCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(EcoSpacing.sm))
            Text(
                text = title,
                style = EcoType.titleMd,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = EcoIcons.ChevronRight,
                contentDescription = if (expanded) "Contraer $title" else "Expandir $title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(if (expanded) 90f else 0f),
            )
        }
        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = EcoSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun PriorityContent() {
    Paragraph(
        "Cada reporte recibe un puntaje de 0 a 100. El servidor combina cuatro " +
            "factores con estos pesos de referencia:",
    )
    Bullet("Tipo de residuo", "60 % · riesgo sanitario y ambiental del material según el catálogo de EcoSoft.")
    Bullet("Exposición alrededor", "20 % · cercanía a una escuela, centro de salud o cuerpo de agua.")
    Bullet("Recurrencia", "15 % · reportes de los últimos 30 días a 50 m del punto o tramo. Cinco reportes adicionales completan el aporte.")
    Bullet("Percepción ciudadana", "5 % · valoración de la persona que reporta.")
    Paragraph("El artículo 30 del Decreto Legislativo 1278 orienta qué se considera peligroso. Los porcentajes corresponden a la operación de EcoSoft.")
    Paragraph(
        "El resultado se clasifica en alta desde 67, media desde 34 y baja por debajo de 34. Un residuo peligroso queda como mínimo en prioridad media con la configuración de referencia.",
    )
    Paragraph(
        "Los pesos pueden ajustarse por configuración del servidor. El desglose " +
            "exacto de un reporte, con su versión de configuración, sigue " +
            "disponible en el detalle municipal.",
        small = true,
    )
}

@Composable
private fun WasteContent(onOpenCategories: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    Paragraph(
        "La NTP 900.058:2019 asigna cuatro colores al almacenamiento de residuos municipales. " +
            "EcoSoft añade una sección de manejo especial para residuos como los aparatos eléctricos y electrónicos.",
    )
    WasteStream.entries.forEach { stream ->
        val colors = EcoTheme.colors.streamFor(stream.colorToken)
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .padding(top = 5.dp)
                    .size(12.dp)
                    .background(colors.color, CircleShape),
            )
            Spacer(Modifier.width(EcoSpacing.sm))
            Column(Modifier.weight(1f)) {
                Text(
                    text = stream.label,
                    style = EcoType.labelLg,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stream.examples.take(3).joinToString(" · ") +
                        if (stream.examples.size > 3) "…" else "",
                    style = EcoType.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    EcoTextAction(
        text = "Ver catálogo completo",
        onClick = onOpenCategories,
    )
    EcoTextAction("Código de colores del MINAM", {
        uriHandler.openUri("https://www.minam.gob.pe/gestion-de-residuos-solidos/norma-tecnica-peruana-de-colores-ntp-900-058-2019/")
    })
    EcoTextAction("Guía del MINAM sobre aparatos eléctricos y electrónicos", {
        uriHandler.openUri("https://www.gob.pe/institucion/minam/informes-publicaciones/1503643-regimen-especial-de-gestion-y-manejo-de-residuos-de-aparatos-electricos-y-electronicos")
    })
}

@Composable
private fun ZonesContent() {
    Paragraph(
        "Las zonas sensibles son lugares que deben protegerse: colegios, cuerpos " +
            "de agua, centros de salud y otros receptores. La municipalidad las " +
            "puede registrar y gestionar zonas. En los lugares cartografiados se conserva el contorno cuando está disponible. Si solo se conoce un punto, se usa un radio de referencia.",
    )
    Paragraph(
        "Cada tipo de zona tiene un peso de referencia.",
    )
    Bullet("Cuerpo de agua", "1.0 · la influencia más alta.")
    Bullet("Colegio", "0,90.")
    Bullet("Centro de salud", "0,80.")
    Bullet("Otro receptor", "0,60.")
    Paragraph(
        "Si el reporte cae dentro del radio de la zona o a menos de 300 m de su " +
            "borde, su puntaje de proximidad sube; cuanto más cerca, mayor el " +
            "aporte.",
        small = true,
    )
    Text(
        text = "Tipos: " + listOf(
            SensitiveZone.TYPE_SCHOOL,
            SensitiveZone.TYPE_WATER,
            SensitiveZone.TYPE_HEALTH,
            SensitiveZone.TYPE_OTHER,
        ).joinToString(" · ") { SensitiveZone.typeLabel(it) },
        style = EcoType.caption,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LifecycleContent() {
    Paragraph("Todo reporte pasa por estos estados:")
    Bullet("Pendiente", "recibido y esperando que la municipalidad lo tome.")
    Bullet("En atención", "alguien ya está trabajando en el punto.")
    Bullet("Resuelto", "la atención terminó.")
    Paragraph(
        "La municipalidad puede iniciar la atención, marcarla resuelta, devolver " +
            "el reporte a pendiente o reabrirlo. Devolver y reabrir piden una " +
            "nota. Si dos personas cambian el estado a la vez, la app avisa y " +
            "recarga el reporte para evitar pisar cambios.",
    )
    Paragraph(
        "Como ciudadano puedes seguir el estado y el historial en Mis reportes.",
        small = true,
    )
}

@Composable
private fun PrivacyContent() {
    Paragraph(
        "EcoSoft utiliza tu nombre y correo para gestionar la cuenta. La foto, el lugar " +
            "y los datos que confirmas ayudan a priorizar el reporte y dar seguimiento a su atención.",
    )
    Paragraph(
        "Puedes usar el GPS o marcar el lugar manualmente. Un borrador se guarda en tu teléfono " +
            "hasta que lo envías o lo descartas.",
    )
    Paragraph(
        "Al eliminar la cuenta desde Perfil se desactiva el acceso y se sustituyen tus datos " +
            "de identificación. La evidencia del reporte puede conservarse para su atención.",
        small = true,
    )
}

@Composable
private fun Paragraph(text: String, small: Boolean = false) {
    Text(
        text = text,
        style = if (small) EcoType.bodySm else EcoType.bodyMd,
        color = if (small) {
            MaterialTheme.colorScheme.onSurfaceVariant
        } else {
            MaterialTheme.colorScheme.onSurface
        },
    )
}

@Composable
private fun Bullet(title: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = EcoType.labelLg)
        Text(text, style = EcoType.bodyMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
