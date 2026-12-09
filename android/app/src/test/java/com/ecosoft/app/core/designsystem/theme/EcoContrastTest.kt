package com.ecosoft.app.core.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DESIGN.md §Typography and NTP 900.058 require body text contrast >= 4.5:1.
 * This test locks the token pairs that are used for body-sized text.
 */
class EcoContrastTest {
    private fun contrast(foreground: Color, background: Color): Double {
        val a = foreground.luminance()
        val b = background.luminance()
        return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
    }

    private fun assertPair(name: String, foreground: Color, background: Color) {
        val ratio = contrast(foreground, background)
        assertTrue("$name must be >= 4.5:1 but was ${"%.2f".format(ratio)}", ratio >= 4.5)
    }

    @Test
    fun `dark body and container pairs meet WCAG AA`() {
        assertPair("onSurface/surface", DarkOnSurface, DarkSurface)
        assertPair("onBackground/background", DarkOnBackground, DarkBackground)
        assertPair("onPrimary/primary", DarkOnPrimary, DarkPrimary)
        assertPair("onPrimaryContainer/primaryContainer", DarkOnPrimaryContainer, DarkPrimaryContainer)
        assertPair("onSecondaryContainer/secondaryContainer", DarkOnSecondaryContainer, DarkSecondaryContainer)
        assertPair("onTertiaryContainer/tertiaryContainer", DarkOnTertiaryContainer, DarkTertiaryContainer)
        assertPair("onErrorContainer/errorContainer", DarkOnErrorContainer, DarkErrorContainer)
        assertPair("onSuccessContainer/successContainer", DarkOnSuccessContainer, DarkSuccessContainer)
        assertPair("onWarningContainer/warningContainer", DarkOnWarningContainer, DarkWarningContainer)
    }

    @Test
    fun `light body and container pairs meet WCAG AA`() {
        assertPair("onSurface/surface", LightOnSurface, LightSurface)
        assertPair("onBackground/background", LightOnBackground, LightBackground)
        assertPair("onPrimary/primary", LightOnPrimary, LightPrimary)
        assertPair("onPrimaryContainer/primaryContainer", LightOnPrimaryContainer, LightPrimaryContainer)
        assertPair("onSecondaryContainer/secondaryContainer", LightOnSecondaryContainer, LightSecondaryContainer)
        assertPair("onTertiaryContainer/tertiaryContainer", LightOnTertiaryContainer, LightTertiaryContainer)
        assertPair("onErrorContainer/errorContainer", LightOnErrorContainer, LightErrorContainer)
        assertPair("onSuccessContainer/successContainer", LightOnSuccessContainer, LightSuccessContainer)
        assertPair("onWarningContainer/warningContainer", LightOnWarningContainer, LightWarningContainer)
    }

    @Test
    fun `report status labels remain legible in both themes`() {
        listOf(LightReportStatuses, DarkReportStatuses).forEach { palette ->
            palette.forEach { (status, colors) ->
                assertPair(status.label, colors.onContainer, colors.container)
            }
        }
    }

    @Test
    fun `normative stream text pairs meet WCAG AA in both themes`() {
        listOf(DarkExtendedColors, LightExtendedColors).forEach { colors ->
            val streams = listOf(
                colors.streamGreen,
                colors.streamBlack,
                colors.streamBrown,
                colors.streamRed,
                colors.streamSpecial,
            )
            streams.forEach { stream ->
                assertPair("stream onContainer/container", stream.onContainer, stream.container)
            }
        }
    }
}
