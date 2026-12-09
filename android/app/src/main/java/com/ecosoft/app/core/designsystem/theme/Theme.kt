package com.ecosoft.app.core.designsystem.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

val LocalEcoColors = staticCompositionLocalOf { LightExtendedColors }
val LocalEcoDarkTheme = staticCompositionLocalOf { false }
val LocalEcoMotion = staticCompositionLocalOf { EcoMotionState(reducedMotion = false) }

object EcoTheme {
    val colors: EcoExtendedColors
        @Composable get() = LocalEcoColors.current

    val motion: EcoMotionState
        @Composable get() = LocalEcoMotion.current
}

/**
 * Light-first theme. Dynamic colour is deliberately disabled to preserve the
 * EcoSoft brand; the dark scheme is the low-light counterpart from DESIGN.md.
 */
@Composable
fun EcoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    reducedMotion: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val animatorScale = if (reducedMotion == null) rememberAnimatorScale() else if (reducedMotion) 0f else 1f
    val motion = remember(animatorScale) { EcoMotionState(reducedMotion = animatorScale == 0f, animatorScale = animatorScale) }
    val colorScheme = if (darkTheme) EcoDarkColorScheme else EcoLightColorScheme
    val extendedColors = if (darkTheme) DarkExtendedColors else LightExtendedColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            view.context.findActivity()?.window?.let { window ->
                @Suppress("DEPRECATION")
                window.statusBarColor = colorScheme.surface.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = colorScheme.surface.toArgb()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    CompositionLocalProvider(
        LocalEcoColors provides extendedColors,
        LocalEcoDarkTheme provides darkTheme,
        LocalEcoMotion provides motion,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = EcoType.asTypography(),
            shapes = EcoShapes,
            content = content,
        )
    }
}

@Composable
private fun rememberAnimatorScale(): Float {
    val context = LocalView.current.context
    var scale by remember(context) { mutableFloatStateOf(readAnimatorScale(context)) }
    DisposableEffect(context) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                scale = readAnimatorScale(context)
            }
        }
        context.contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
            false,
            observer,
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return scale
}

private fun readAnimatorScale(context: Context): Float =
    Settings.Global.getFloat(
        context.contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    )

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
