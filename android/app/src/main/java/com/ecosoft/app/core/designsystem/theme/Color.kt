package com.ecosoft.app.core.designsystem.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.ecosoft.app.domain.model.ReportStatus

/**
 * EcoSoft interface colours for light and dark themes. Every literal in the app MUST come from
 * this file (or the stream extension below, which DESIGN.md authorises as a
 * legal identifier of NTP 900.058:2019).
 */

// region Light and dark palettes

internal val DarkPrimary = Color(0xFF2E7D32)
internal val DarkOnPrimary = Color(0xFFFFFFFF)
internal val DarkPrimaryContainer = Color(0xFF244C32)
internal val DarkOnPrimaryContainer = Color(0xFFF1F7F2)
internal val DarkSecondary = Color(0xFF4CAF50)
internal val DarkOnSecondary = Color(0xFF0B2D1B)
internal val DarkSecondaryContainer = Color(0xFF244C32)
internal val DarkOnSecondaryContainer = Color(0xFFF1F7F2)
internal val DarkTertiary = Color(0xFF9CCC65)
internal val DarkOnTertiary = Color(0xFF0B2D1B)
internal val DarkTertiaryContainer = Color(0xFF244C32)
internal val DarkOnTertiaryContainer = Color(0xFFF1F7F2)
internal val DarkError = Color(0xFFEF9A9A)
internal val DarkOnError = Color(0xFF690005)
internal val DarkErrorContainer = Color(0xFF93000A)
internal val DarkOnErrorContainer = Color(0xFFFFCDD2)
internal val DarkBackground = Color(0xFF101011)
internal val DarkOnBackground = Color(0xFFF1F7F2)
internal val DarkSurface = DarkBackground
internal val DarkSurfaceDim = DarkBackground
internal val DarkSurfaceBright = Color(0xFF383D39)
internal val DarkSurfaceContainerLowest = DarkBackground
internal val DarkSurfaceContainerLow = Color(0xFF202324)
internal val DarkSurfaceContainer = Color(0xFF17191A)
internal val DarkSurfaceContainerHigh = Color(0xFF282D2A)
internal val DarkSurfaceContainerHighest = Color(0xFF313732)
internal val DarkOnSurface = Color(0xFFF1F7F2)
internal val DarkSurfaceVariant = DarkSurfaceContainerHighest
internal val DarkOnSurfaceVariant = Color(0xFFB8CDBD)
internal val DarkOutline = Color(0xFF8BAB95)
internal val DarkOutlineVariant = Color(0xFF49524D)
internal val DarkInverseSurface = Color(0xFFF1F7F2)
internal val DarkInverseOnSurface = Color(0xFF26332B)
internal val DarkInversePrimary = Color(0xFF0B6623)
internal val DarkSuccess = Color(0xFF4CAF50)
internal val DarkOnSuccess = Color(0xFF0B2D1B)
internal val DarkSuccessContainer = Color(0xFF244C32)
internal val DarkOnSuccessContainer = Color(0xFFD2F0D2)
internal val DarkWarning = Color(0xFFF4B740)
internal val DarkOnWarning = Color(0xFF3E2A00)
internal val DarkWarningContainer = Color(0xFF5C4000)
internal val DarkOnWarningContainer = Color(0xFFFFF9C4)

internal val LightPrimary = Color(0xFF0B6623)
internal val LightOnPrimary = Color(0xFFFFFFFF)
internal val LightPrimaryContainer = Color(0xFFE8F5E9)
internal val LightOnPrimaryContainer = Color(0xFF0B6623)
internal val LightSecondary = Color(0xFF4CAF50)
internal val LightOnSecondary = Color(0xFF172C1D)
internal val LightSecondaryContainer = Color(0xFFE8F5E9)
internal val LightOnSecondaryContainer = Color(0xFF26332B)
internal val LightTertiary = Color(0xFFA4E063)
internal val LightOnTertiary = Color(0xFF26332B)
internal val LightTertiaryContainer = Color(0xFFE8F5E9)
internal val LightOnTertiaryContainer = Color(0xFF26332B)
internal val LightError = Color(0xFFD32F2F)
internal val LightOnError = Color(0xFFFFFFFF)
internal val LightErrorContainer = Color(0xFFFFCDD2)
internal val LightOnErrorContainer = Color(0xFF7F0000)
internal val LightBackground = Color(0xFFFFFFFF)
internal val LightOnBackground = Color(0xFF26332B)
internal val LightSurface = Color(0xFFFFFFFF)
internal val LightSurfaceDim = Color(0xFFDCE7DE)
internal val LightSurfaceBright = Color(0xFFFFFFFF)
internal val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
internal val LightSurfaceContainerLow = Color(0xFFFFFFFF)
internal val LightSurfaceContainer = Color(0xFFF5F9F5)
internal val LightSurfaceContainerHigh = Color(0xFFF5F9F5)
internal val LightSurfaceContainerHighest = Color(0xFFE8F5E9)
internal val LightOnSurface = Color(0xFF26332B)
internal val LightSurfaceVariant = Color(0xFFE8F5E9)
internal val LightOnSurfaceVariant = Color(0xFF64746A)
internal val LightOutline = Color(0xFF64746A)
internal val LightOutlineVariant = Color(0xFFDCE7DE)
internal val LightInverseSurface = Color(0xFF26332B)
internal val LightInverseOnSurface = Color(0xFFF1F7F2)
internal val LightInversePrimary = Color(0xFFA4E063)
internal val LightSuccess = Color(0xFF2E7D32)
internal val LightOnSuccess = Color(0xFFFFFFFF)
internal val LightSuccessContainer = Color(0xFFE8F5E9)
internal val LightOnSuccessContainer = Color(0xFF0B6623)
internal val LightWarning = Color(0xFFF4B740)
internal val LightOnWarning = Color(0xFF1A241C)
internal val LightWarningContainer = Color(0xFFFFF9C4)
internal val LightOnWarningContainer = Color(0xFF5D4000)

// endregion

internal val EcoDarkColorScheme: ColorScheme = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    inversePrimary = DarkInversePrimary,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackground,
    onBackground = DarkOnBackground,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceTint = DarkPrimary,
    inverseSurface = DarkInverseSurface,
    inverseOnSurface = DarkInverseOnSurface,
    error = DarkError,
    onError = DarkOnError,
    errorContainer = DarkErrorContainer,
    onErrorContainer = DarkOnErrorContainer,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    scrim = Color(0xFF000000),
    surfaceBright = DarkSurfaceBright,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceDim = DarkSurfaceDim,
)

internal val EcoLightColorScheme: ColorScheme = lightColorScheme(
    primary = LightPrimary,
    onPrimary = LightOnPrimary,
    primaryContainer = LightPrimaryContainer,
    onPrimaryContainer = LightOnPrimaryContainer,
    inversePrimary = LightInversePrimary,
    secondary = LightSecondary,
    onSecondary = LightOnSecondary,
    secondaryContainer = LightSecondaryContainer,
    onSecondaryContainer = LightOnSecondaryContainer,
    tertiary = LightTertiary,
    onTertiary = LightOnTertiary,
    tertiaryContainer = LightTertiaryContainer,
    onTertiaryContainer = LightOnTertiaryContainer,
    background = LightBackground,
    onBackground = LightOnBackground,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceTint = LightPrimary,
    inverseSurface = LightInverseSurface,
    inverseOnSurface = LightInverseOnSurface,
    error = LightError,
    onError = LightOnError,
    errorContainer = LightErrorContainer,
    onErrorContainer = LightOnErrorContainer,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    scrim = Color(0xFF000000),
    surfaceBright = LightSurfaceBright,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceDim = LightSurfaceDim,
)

/** A normative waste-stream colour: dot/icon, container and high-contrast text. */
@Immutable
data class StreamColors(
    val color: Color,
    val container: Color,
    val onContainer: Color,
)

private val PendingAmber = Color(0xFFF4B740)
private val InAttentionBlue = Color(0xFF3984D6)
private val ResolvedGreen = Color(0xFF4CAF50)

internal val LightReportStatuses = mapOf(
    ReportStatus.PENDING to StreamColors(PendingAmber, Color(0xFFFFECC6), Color(0xFF594000)),
    ReportStatus.IN_ATTENTION to StreamColors(InAttentionBlue, Color(0xFFE0EFFF), Color(0xFF173D70)),
    ReportStatus.RESOLVED to StreamColors(ResolvedGreen, LightPrimaryContainer, LightPrimary),
)

internal val DarkReportStatuses = mapOf(
    ReportStatus.PENDING to StreamColors(PendingAmber, Color(0xFF4D381A), Color(0xFFFFD98D)),
    ReportStatus.IN_ATTENTION to StreamColors(InAttentionBlue, Color(0xFF1C3F62), Color(0xFFCBE3FF)),
    ReportStatus.RESOLVED to StreamColors(ResolvedGreen, DarkPrimaryContainer, Color(0xFFC9EFCC)),
)

@Composable
internal fun reportStatusColors(status: ReportStatus): StreamColors =
    (if (LocalEcoDarkTheme.current) DarkReportStatuses else LightReportStatuses).getValue(status)

/**
 * Design-system extensions not expressible in Material 3: success, warning and
 * the five NTP 900.058:2019 stream colours. Green/red reuse the semantic pairs.
 */
@Immutable
data class EcoExtendedColors(
    val success: Color,
    val onSuccess: Color,
    val successContainer: Color,
    val onSuccessContainer: Color,
    val warning: Color,
    val onWarning: Color,
    val warningContainer: Color,
    val onWarningContainer: Color,
    val priorityHigh: Color,
    val onPriorityHigh: Color,
    val priorityHighContainer: Color,
    val onPriorityHighContainer: Color,
    val priorityMedium: Color,
    val onPriorityMedium: Color,
    val priorityMediumContainer: Color,
    val onPriorityMediumContainer: Color,
    val priorityLow: Color,
    val onPriorityLow: Color,
    val priorityLowContainer: Color,
    val onPriorityLowContainer: Color,
    val streamGreen: StreamColors,
    val streamBlack: StreamColors,
    val streamBrown: StreamColors,
    val streamRed: StreamColors,
    val streamSpecial: StreamColors,
)

internal val DarkExtendedColors = EcoExtendedColors(
    success = DarkSuccess,
    onSuccess = DarkOnSuccess,
    successContainer = DarkSuccessContainer,
    onSuccessContainer = DarkOnSuccessContainer,
    warning = DarkWarning,
    onWarning = DarkOnWarning,
    warningContainer = DarkWarningContainer,
    onWarningContainer = DarkOnWarningContainer,
    priorityHigh = DarkError,
    onPriorityHigh = DarkOnError,
    priorityHighContainer = DarkErrorContainer,
    onPriorityHighContainer = DarkOnErrorContainer,
    priorityMedium = DarkWarning,
    onPriorityMedium = DarkOnWarning,
    priorityMediumContainer = DarkWarningContainer,
    onPriorityMediumContainer = DarkOnWarningContainer,
    priorityLow = DarkSuccess,
    onPriorityLow = DarkOnSuccess,
    priorityLowContainer = DarkSuccessContainer,
    onPriorityLowContainer = DarkOnSuccessContainer,
    streamGreen = StreamColors(
        color = DarkSuccess,
        container = DarkSuccessContainer,
        onContainer = DarkOnSuccessContainer,
    ),
    streamBlack = StreamColors(
        // The norm's "black" is a dark neutral; on a dark canvas it is rendered
        // with the outline tone so the dot never disappears.
        color = DarkOutline,
        container = DarkSurfaceContainerHighest,
        onContainer = DarkOnSurface,
    ),
    streamBrown = StreamColors(
        color = Color(0xFFE0B68E),
        container = Color(0xFF5A3A22),
        onContainer = Color(0xFFFFDCC1),
    ),
    streamRed = StreamColors(
        color = DarkError,
        container = DarkErrorContainer,
        onContainer = DarkOnErrorContainer,
    ),
    streamSpecial = StreamColors(
        // DESIGN.md: the norm assigns no colour; use outline + highest surface.
        color = DarkOutline,
        container = DarkSurfaceContainerHighest,
        onContainer = DarkOnSurface,
    ),
)

internal val LightExtendedColors = EcoExtendedColors(
    success = LightSuccess,
    onSuccess = LightOnSuccess,
    successContainer = LightSuccessContainer,
    onSuccessContainer = LightOnSuccessContainer,
    warning = LightWarning,
    onWarning = LightOnWarning,
    warningContainer = LightWarningContainer,
    onWarningContainer = LightOnWarningContainer,
    priorityHigh = LightError,
    onPriorityHigh = LightOnError,
    priorityHighContainer = LightErrorContainer,
    onPriorityHighContainer = LightOnErrorContainer,
    priorityMedium = LightWarning,
    onPriorityMedium = LightOnWarning,
    priorityMediumContainer = LightWarningContainer,
    onPriorityMediumContainer = LightOnWarningContainer,
    priorityLow = LightSuccess,
    onPriorityLow = LightOnSuccess,
    priorityLowContainer = LightSuccessContainer,
    onPriorityLowContainer = LightOnSuccessContainer,
    streamGreen = StreamColors(
        color = LightSuccess,
        container = LightSuccessContainer,
        onContainer = LightOnSuccessContainer,
    ),
    streamBlack = StreamColors(
        // A green-tinted near-black; reuses the light inverse-surface tone so
        // the dot reads on sage surfaces without adding a new literal.
        color = LightInverseSurface,
        container = LightSurfaceContainerHighest,
        onContainer = LightOnSurface,
    ),
    streamBrown = StreamColors(
        color = Color(0xFF6B4423),
        container = Color(0xFFF5DEC8),
        onContainer = Color(0xFF2B1700),
    ),
    streamRed = StreamColors(
        color = LightError,
        container = LightErrorContainer,
        onContainer = LightOnErrorContainer,
    ),
    streamSpecial = StreamColors(
        color = LightOutline,
        container = LightSurfaceContainerHighest,
        onContainer = LightOnSurface,
    ),
)
