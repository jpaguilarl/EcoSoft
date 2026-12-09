package com.ecosoft.app.core.designsystem.theme

import android.content.Context
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val Context.appearanceStore by preferencesDataStore(name = "ecosoft_appearance")
private val appearanceKey = stringPreferencesKey("theme_mode")

internal enum class ThemeMode(val label: String) {
    SYSTEM("Sistema"),
    LIGHT("Claro"),
    DARK("Oscuro"),
}

internal data class AppAppearance(val mode: ThemeMode, val select: (ThemeMode) -> Unit)

internal val LocalAppAppearance = staticCompositionLocalOf { AppAppearance(ThemeMode.SYSTEM) {} }

@Composable
internal fun EcoAppAppearance(content: @Composable () -> Unit) {
    val store = LocalContext.current.applicationContext.appearanceStore
    val modes = remember(store) {
        store.data.catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }.map { preferences -> ThemeMode.entries.firstOrNull { it.name == preferences[appearanceKey] } ?: ThemeMode.SYSTEM }
    }
    val mode by modes.collectAsState(initial = ThemeMode.SYSTEM)
    val scope = rememberCoroutineScope()
    val appearance = AppAppearance(mode) { selected ->
        scope.launch { store.edit { it[appearanceKey] = selected.name } }
    }
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(LocalAppAppearance provides appearance) {
        EcoTheme(darkTheme = dark, content = content)
    }
}
