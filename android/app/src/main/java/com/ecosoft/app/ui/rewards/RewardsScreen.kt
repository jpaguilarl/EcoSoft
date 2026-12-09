package com.ecosoft.app.ui.rewards

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoLoading
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.EcoTopBar
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.core.network.RewardProduct
import com.ecosoft.app.core.network.RewardRedemption
import com.ecosoft.app.core.network.RewardWallet
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class WalletSection(val label: String) {
    CATALOG("Catálogo"), REDEMPTIONS("Mis canjes"), CREDITS("Acreditados"),
}

@Composable
fun RewardsScreen(
    municipal: Boolean,
    onBack: () -> Unit,
    viewModel: RewardsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var productToRedeem by remember { mutableStateOf<RewardProduct?>(null) }
    var section by rememberSaveable { mutableStateOf(WalletSection.CATALOG) }
    LaunchedEffect(municipal) { viewModel.load(municipal) }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        EcoTopBar(
            title = if (municipal) "Gestionar canjes" else "Mis bonificaciones",
            navigationIcon = EcoIcons.Back,
            onNavigationClick = onBack,
        )
        LazyColumn(
            contentPadding = PaddingValues(EcoSpacing.page),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
        ) {
            state.message?.let { message ->
                item {
                    EcoCard(Modifier.fillMaxWidth()) {
                        Text(message, style = EcoType.bodyMd)
                        EcoTextAction("Actualizar", { viewModel.load(municipal) }, enabled = !state.working)
                    }
                }
            }
            if (state.working && state.wallet == null && state.requests == null) {
                item { EcoLoading(rows = 3) }
            }
            state.wallet?.let { wallet ->
                item { WalletBalance(wallet) }
                item {
                    WalletSections(section) { section = it }
                }
                when (section) {
                    WalletSection.CATALOG -> {
                        item {
                            WalletSectionTitle("Catálogo de recompensas", "Consulta las recompensas que puedes solicitar con tus ecopuntos.")
                        }
                        if (wallet.balance < wallet.minimumBalance) item {
                            WalletEmpty(
                                "Canjes desde ${wallet.minimumBalance} ecopuntos",
                                "Te faltan ${wallet.minimumBalance - wallet.balance} ecopuntos para poder canjear.",
                            )
                        }
                        if (wallet.products.isEmpty()) item {
                            WalletEmpty("Catálogo sin publicaciones", "Aquí aparecerán las recompensas que publique la municipalidad.")
                        }
                        items(wallet.products, key = { "product-${it.id}" }) { product ->
                            EcoCard(Modifier.fillMaxWidth()) {
                                if (product.imageUrl != null) com.ecosoft.app.ui.common.EcoAsyncImage(
                                    product.imageUrl, null, Modifier.fillMaxWidth().height(108.dp), authenticated = false,
                                )
                                Text(product.name, style = EcoType.titleMd)
                                Text("${product.category.replaceFirstChar { it.uppercase() }} · ${product.cost} ecopuntos", style = EcoType.bodySm)
                                Text(
                                    if (product.stock == 0) "Agotado" else "${product.stock} disponibles · ${product.remaining} canjes restantes",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = EcoType.caption,
                                )
                                EcoTextAction("Solicitar canje", { productToRedeem = product },
                                    enabled = !state.working && product.stock > 0 && product.remaining > 0 &&
                                        wallet.balance >= maxOf(wallet.minimumBalance, product.cost))
                            }
                        }
                    }
                    WalletSection.REDEMPTIONS -> {
                        item { WalletSectionTitle("Mis canjes", "Revisa el estado y la referencia de cada recompensa solicitada.") }
                        if (wallet.redemptions.isEmpty()) item {
                            WalletEmpty("Todavía no tienes canjes", "Tus solicitudes aparecerán aquí cuando elijas una recompensa.")
                        }
                        items(wallet.redemptions, key = { "redemption-${it.id}" }) { RedemptionCard(it) }
                    }
                    WalletSection.CREDITS -> {
                        item { WalletSectionTitle("Puntos acreditados", "Cada reporte validado por la municipalidad suma puntos a tu saldo.") }
                        if (wallet.credits.isEmpty()) item {
                            WalletEmpty("Todavía no tienes puntos acreditados", "Aquí verás los reportes que ya sumaron ecopuntos.")
                        }
                        items(wallet.credits, key = { "credit-${it.reportId}" }) { credit ->
                            EcoCard(Modifier.fillMaxWidth()) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Reporte validado", style = EcoType.titleMd)
                                    Text("+${wallet.pointsPerReport}", style = EcoType.titleMd, color = MaterialTheme.colorScheme.primary)
                                }
                                Text(displayDate(credit.awardedAt), style = EcoType.caption, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            state.requests?.let { requests ->
                if (requests.isEmpty()) item {
                    WalletEmpty("Sin solicitudes por atender", "Los canjes solicitados o aprobados aparecerán aquí.")
                }
                items(requests, key = { it.id }) { request ->
                    RedemptionCard(request) {
                        Row(horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm)) {
                            val pending = request.status == "solicitado"
                            EcoTextAction(
                                if (pending) "Aprobar" else "Entregado",
                                { viewModel.review(request.id, if (pending) "aprobado" else "entregado") },
                                enabled = !state.working,
                            )
                            EcoTextAction(
                                "Rechazar",
                                { viewModel.review(request.id, "rechazado") },
                                enabled = !state.working,
                            )
                        }
                    }
                }
            }
        }
    }
    productToRedeem?.let { product ->
        AlertDialog(
            onDismissRequest = { productToRedeem = null },
            title = { Text("Confirmar canje") },
            text = { Text("Se reservarán ${product.cost} puntos para ${product.name}. Te quedarán ${(state.wallet?.balance ?: 0) - product.cost} puntos. Consulta la referencia en Mis canjes.") },
            confirmButton = {
                EcoPrimaryButton("Confirmar", {
                    productToRedeem = null
                    viewModel.redeem(product)
                })
            },
            dismissButton = { EcoTextAction("Cancelar", { productToRedeem = null }) },
        )
    }
}

@Composable
private fun WalletBalance(wallet: RewardWallet) {
    val scheme = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = EcoShape.lg, color = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer) {
        Column(Modifier.padding(EcoSpacing.page), verticalArrangement = Arrangement.spacedBy(EcoSpacing.sm)) {
            Row(horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Icon(EcoIcons.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("Saldo disponible", style = EcoType.labelLg)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(EcoSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(wallet.balance.toString(), style = EcoType.headlineLg)
                Text("ecopuntos", style = EcoType.titleMd)
            }
            LinearProgressIndicator(
                progress = { (wallet.balance.toFloat() / wallet.minimumBalance.coerceAtLeast(1)).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
                color = scheme.onPrimaryContainer,
                trackColor = scheme.onPrimaryContainer.copy(alpha = 0.18f),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Meta de canje", style = EcoType.caption)
                Text("${wallet.minimumBalance} ecopuntos", style = EcoType.labelLg)
            }
            Text("+${wallet.pointsPerReport} por cada reporte que valide la municipalidad.", style = EcoType.bodySm)
        }
    }
}

@Composable
private fun WalletSections(selected: WalletSection, onSelect: (WalletSection) -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = EcoShape.md, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WalletSection.entries.forEach { section ->
                val checked = selected == section
                Surface(
                    Modifier.weight(1f).selectable(checked) { onSelect(section) },
                    shape = EcoShape.sm,
                    color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                    contentColor = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Box(Modifier.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text(section.label, style = EcoType.labelLg)
                    }
                }
            }
        }
    }
}

@Composable
private fun WalletSectionTitle(title: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
        Text(title, style = EcoType.headlineMd)
        Text(detail, style = EcoType.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun WalletEmpty(title: String, detail: String) {
    Surface(Modifier.fillMaxWidth(), shape = EcoShape.md, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(EcoSpacing.md), verticalArrangement = Arrangement.spacedBy(EcoSpacing.xs)) {
            Text(title, style = EcoType.titleMd)
            Text(detail, style = EcoType.bodySm, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun RedemptionCard(redemption: RewardRedemption, actions: @Composable () -> Unit = {}) {
    EcoCard(Modifier.fillMaxWidth()) {
        Text(redemption.product, style = EcoType.titleMd)
        Text("${redemption.cost} puntos · ${redemption.status.replaceFirstChar { it.uppercase() }}")
        Text(
            "Referencia ${redemption.id.take(8).uppercase()} · ${displayDate(redemption.createdAt)}",
            style = EcoType.bodySm,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        actions()
    }
}

private fun displayDate(value: String): String = runCatching {
    Instant.parse(value).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
}.getOrDefault(value)
