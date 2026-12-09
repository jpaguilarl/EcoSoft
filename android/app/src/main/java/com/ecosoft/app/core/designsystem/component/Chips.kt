package com.ecosoft.app.core.designsystem.component

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.core.designsystem.theme.StreamColors
import com.ecosoft.app.core.designsystem.theme.streamFor
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.core.designsystem.theme.reportStatusColors
import com.ecosoft.app.domain.model.WasteStream

private data class ChipPalette(
    val container: Color,
    val onContainer: Color,
    val icon: ImageVector,
)

@Composable
private fun priorityPalette(priority: Priority): ChipPalette = when (priority) {
    Priority.HIGH -> ChipPalette(
        EcoTheme.colors.priorityHighContainer,
        EcoTheme.colors.onPriorityHighContainer,
        EcoIcons.Warning,
    )
    Priority.MEDIUM -> ChipPalette(
        EcoTheme.colors.priorityMediumContainer,
        EcoTheme.colors.onPriorityMediumContainer,
        EcoIcons.Schedule,
    )
    Priority.LOW -> ChipPalette(
        EcoTheme.colors.priorityLowContainer,
        EcoTheme.colors.onPriorityLowContainer,
        EcoIcons.CheckCircle,
    )
}

/**
 * Priority chip: colour is never the only signal. The label always spells the
 * priority and an icon reinforces it.
 */
@Composable
fun PriorityChip(
    priority: Priority,
    modifier: Modifier = Modifier,
) {
    val palette = priorityPalette(priority)
    Row(
        modifier = modifier
            .semantics(mergeDescendants = true) { contentDescription = priority.contentDescription }
            .background(palette.container, EcoShape.default)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = palette.icon,
            contentDescription = null,
            tint = palette.onContainer,
            modifier = Modifier.size(14.dp),
        )
        Text(
            text = "Prioridad ${priority.label.lowercase()}",
            style = EcoType.labelSm,
            color = palette.onContainer,
        )
    }
}

/** Status chip: Always icon + text label. */
@Composable
fun StatusChip(
    status: ReportStatus,
    modifier: Modifier = Modifier,
) {
    val palette = reportStatusColors(status)
    val icon = when (status) {
        ReportStatus.PENDING -> EcoIcons.Pending
        ReportStatus.IN_ATTENTION -> EcoIcons.InProgress
        ReportStatus.RESOLVED -> EcoIcons.CheckCircle
    }
    Row(
        modifier = modifier
            .background(palette.container, EcoShape.full)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .heightIn(min = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onTertiary,
            modifier = Modifier
                .size(20.dp)
                .background(palette.color, EcoShape.full)
                .padding(3.dp),
        )
        Text(text = status.label, style = EcoType.labelSm, color = palette.onContainer)
    }
}

/**
 * Normative stream badge: a 10 dp dot plus the stream name. The compact variant
 * fits report lists. Text is always present so colour is never the only cue.
 */
@Composable
fun StreamBadge(
    stream: WasteStream,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors: StreamColors = EcoTheme.colors.streamFor(stream.colorToken)
    Row(
        modifier = modifier
            .semantics(mergeDescendants = true) { contentDescription = stream.contentDescription }
            .background(colors.container, EcoShape.full)
            .padding(
                horizontal = if (compact) EcoSpacing.sm else 10.dp,
                vertical = if (compact) 2.dp else 4.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(EcoSpacing.sm),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(colors.color, EcoShape.full)
                .border(1.dp, colors.onContainer.copy(alpha = 0.35f), EcoShape.full),
        )
        Text(
            text = stream.label,
            style = if (compact) EcoType.labelSm else EcoType.labelMd,
            color = colors.onContainer,
        )
    }
}

/** Filter chip: 32 dp visual inside a >=48 dp touch target. */
@Composable
fun FilterPill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    indicatorColor: Color? = null,
) {
    Box(
        modifier = modifier
            .heightIn(min = EcoSpacing.minTouchTarget)
            .selectable(selected = selected, onClick = { onClick() }, role = Role.Tab),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 32.dp)
                .background(
                    color = if (selected) {
                        MaterialTheme.colorScheme.secondaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = EcoShape.default,
                )
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (indicatorColor != null) {
                Box(Modifier.size(10.dp).background(indicatorColor, EcoShape.full))
                Spacer(Modifier.width(EcoSpacing.xs))
            }
            Text(
                text = label,
                style = EcoType.labelMd,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}
