package com.ecosoft.app.ui.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.Switch
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosoft.app.BuildConfig
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoDialog
import com.ecosoft.app.core.designsystem.component.EcoSnackbar
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.EcoTextField
import com.ecosoft.app.core.designsystem.component.FilterPill
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.core.designsystem.theme.LocalAppAppearance
import com.ecosoft.app.core.designsystem.theme.ThemeMode
import com.ecosoft.app.domain.model.UserRole
import com.ecosoft.app.core.navigation.Destinations

/**
 * Perfil (D2-T10): avatar con inicial, identidad, rol, accesos futuros y
 * cierre de sesión con confirmación. En debug mantiene la galería de D1.
 */
@Composable
fun ProfileScreen(
    destinations: List<com.ecosoft.app.core.designsystem.component.EcoBottomDestination>,
    selectedRoute: String?,
    onSelect: (String) -> Unit,
    onOpenReports: (() -> Unit)? = null,
    onOpenTerritory: (() -> Unit)? = null,
    onOpenInfo: ((String?) -> Unit)? = null,
    onOpenPrivacy: () -> Unit,
    onOpenRewards: (() -> Unit)? = null,
    onOpenNotifications: (() -> Unit)? = null,
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val user by viewModel.user.collectAsStateWithLifecycle()
    val deleting by viewModel.deleting.collectAsStateWithLifecycle()
    val deleteError by viewModel.deleteError.collectAsStateWithLifecycle()
    var logoutDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var accountOptions by rememberSaveable { mutableStateOf(false) }
    val unreadCount by viewModel.unreadCount.collectAsStateWithLifecycle()
    val impact by viewModel.impact.collectAsStateWithLifecycle()
    val pushEnabled by viewModel.pushEnabled.collectAsStateWithLifecycle()
    LaunchedEffect(user?.id) { viewModel.refreshImpact() }

    com.ecosoft.app.ui.common.EcoShell(
        title = "Perfil",
        destinations = destinations,
        selectedRoute = selectedRoute,
        onSelect = onSelect,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(EcoSpacing.page),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
        ) {
            val current = user
            if (current == null) {
                com.ecosoft.app.core.designsystem.component.EcoLoading(rows = 2)
            } else {
                EcoCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .background(
                                    MaterialTheme.colorScheme.primaryContainer,
                                    RoundedCornerShape(28.dp),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = current.initial,
                                style = EcoType.headlineMd,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                            )
                        }
                        Spacer(Modifier.width(EcoSpacing.md))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = current.displayName,
                                style = EcoType.titleMd,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = current.email,
                                style = EcoType.bodySm,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(EcoSpacing.sm))
                    Row(
                        modifier = Modifier
                            .background(
                                MaterialTheme.colorScheme.secondaryContainer,
                                EcoShape.default,
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = current.role.label,
                            style = EcoType.labelMd,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }

                EcoCard(Modifier.fillMaxWidth()) {
                    val appearance = LocalAppAppearance.current
                    Text("Apariencia", style = EcoType.titleMd)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
                        ThemeMode.entries.forEach { mode ->
                            FilterPill(mode.label, appearance.mode == mode, { appearance.select(mode) })
                        }
                    }
                }

                if (onOpenReports != null) {
                    impact?.let { stats ->
                        EcoCard(Modifier.fillMaxWidth()) {
                            Text("Tu impacto", style = EcoType.titleMd)
                            Text("${stats.sent} enviados · ${stats.resolved} resueltos", style = EcoType.bodyMd)
                            stats.points?.let { points ->
                                val level = if (points >= 200) "Canje habilitado" else "En progreso"
                                Text("$points ecopuntos · $level", style = EcoType.bodySm)
                            }
                        }
                    }
                    ProfileRow(
                        icon = EcoIcons.Map,
                        title = "Mis reportes",
                        subtitle = "Historial y estado de tus reportes",
                        onClick = onOpenReports,
                    )
                }
                if (onOpenTerritory != null) {
                    ProfileRow(
                        icon = EcoIcons.Map,
                        title = "Gestión territorial",
                        subtitle = "Distritos, zonas sensibles y lugares de reciclaje",
                        onClick = onOpenTerritory,
                    )
                }
                if (onOpenNotifications != null) {
                    val unread = unreadCount
                    ProfileRow(
                        icon = EcoIcons.Notifications,
                        title = "Notificaciones",
                        subtitle = if (unread > 0) "$unread sin leer" else "Bandeja y avisos de estado",
                        onClick = onOpenNotifications,
                    )
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Avisos en este teléfono", style = EcoType.labelLg, modifier = Modifier.weight(1f))
                        Switch(checked = pushEnabled, onCheckedChange = viewModel::setPushEnabled)
                    }
                }
                if (onOpenRewards != null) {
                    val citizen = selectedRoute == Destinations.CITIZEN_PROFILE
                    ProfileRow(
                        icon = EcoIcons.CheckCircle,
                        title = if (citizen) "Mis bonificaciones" else "Gestionar canjes",
                        subtitle = if (citizen) "Saldo, recompensas e historial de ecopuntos" else "Solicitudes de ecopuntos",
                        onClick = onOpenRewards,
                    )
                }
                if (onOpenInfo != null) {
                    ProfileRow(
                        icon = EcoIcons.Info,
                        title = "Cómo funciona EcoSoft",
                        subtitle = "Prioridad, residuos, zonas y datos",
                        onClick = { onOpenInfo(null) },
                    )
                }
                ProfileRow(
                    icon = EcoIcons.Info,
                    title = "Privacidad",
                    subtitle = "Datos, ubicación e imágenes",
                    onClick = onOpenPrivacy,
                )

                EcoTextAction(
                    text = "Cerrar sesión",
                    onClick = { logoutDialog = true },
                )
                if (deleteError != null) {
                    EcoSnackbar(
                        message = deleteError!!,
                        modifier = Modifier.padding(top = EcoSpacing.sm),
                    )
                }
                EcoCard(Modifier.fillMaxWidth()) {
                    Text("Gestión de cuenta", style = EcoType.titleMd)
                    EcoTextAction(
                        text = if (accountOptions) "Ocultar opciones de cuenta" else "Ver opciones de cuenta",
                        onClick = { accountOptions = !accountOptions },
                    )
                    if (accountOptions) {
                        ProfileRow(
                            icon = EcoIcons.Delete,
                            title = "Eliminar cuenta",
                            subtitle = "Elimina tu nombre, correo y acceso",
                            onClick = { deleteDialog = true },
                            destructive = true,
                        )
                    }
                }
                Text(
                    text = "EcoSoft ${BuildConfig.VERSION_NAME} (${if (BuildConfig.DEBUG) "debug" else "release"})",
                    style = EcoType.caption,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }

    if (deleteDialog) {
        var confirmation by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { deleteDialog = false },
            title = { Text("Eliminar cuenta permanentemente") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm)) {
                    Text("Se borrarán tu nombre, correo y acceso. Tus reportes se conservarán de forma anónima.")
                    Text("Escribe ELIMINAR para confirmar.")
                    EcoTextField(confirmation, { confirmation = it }, "Confirmación")
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !deleting && confirmation.trim() == "ELIMINAR",
                    onClick = {
                        deleteDialog = false
                        viewModel.deleteAccount()
                    },
                ) { Text("Eliminar definitivamente", color = if (confirmation.trim() == "ELIMINAR") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) }
            },
            dismissButton = { TextButton(onClick = { deleteDialog = false }) { Text("Cancelar") } },
        )
    }

    if (logoutDialog) {
        EcoDialog(
            title = "¿Cerrar sesión?",
            text = "Podrás volver a acceder con la misma cuenta.",
            confirmLabel = "Cerrar sesión",
            onConfirm = {
                logoutDialog = false
                viewModel.logout()
            },
            onDismissRequest = { logoutDialog = false },
            dismissLabel = "Cancelar",
        )
    }
}

@Composable
private fun ProfileRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: (() -> Unit)?,
    destructive: Boolean = false,
) {
    val accent = if (destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primary
    }
    EcoCard(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(EcoSpacing.md))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = EcoType.titleMd,
                    color = if (destructive) accent else MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = subtitle,
                    style = EcoType.bodySm,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (onClick != null) {
                Icon(
                    imageVector = EcoIcons.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
