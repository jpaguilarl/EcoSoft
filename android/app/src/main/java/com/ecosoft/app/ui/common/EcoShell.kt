package com.ecosoft.app.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.RowScope
import com.ecosoft.app.core.designsystem.component.EcoBottomBar
import com.ecosoft.app.core.designsystem.component.EcoBottomDestination
import com.ecosoft.app.core.designsystem.component.EcoTopBar

/**
 * Citizen/municipal shell. Insets are consumed here so destinations respect
 * the system bars.
 */
@Composable
fun EcoShell(
    title: String,
    destinations: List<EcoBottomDestination>,
    selectedRoute: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    showBrand: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        EcoTopBar(
            title = title,
            modifier = Modifier.fillMaxWidth(),
            navigationIcon = if (onBack != null) com.ecosoft.app.core.designsystem.icon.EcoIcons.Back else null,
            onNavigationClick = onBack,
            showBrand = showBrand,
            actions = actions,
        )
        Box(modifier = Modifier.weight(1f)) {
            content()
        }
        EcoBottomBar(
            destinations = destinations,
            selectedRoute = selectedRoute,
            onSelect = onSelect,
        )
    }
}

/** Centered empty state used by every D1 placeholder screen. */
@Composable
fun PlaceholderContent(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    body: String,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(com.ecosoft.app.core.designsystem.theme.EcoSpacing.page),
        contentAlignment = androidx.compose.ui.Alignment.Center,
    ) {
        com.ecosoft.app.core.designsystem.component.EcoEmptyState(
            icon = icon,
            title = title,
            body = body,
        )
    }
}
