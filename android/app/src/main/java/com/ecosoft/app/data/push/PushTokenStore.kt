package com.ecosoft.app.data.push

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.pushDataStore by preferencesDataStore(name = "push_tokens")

/**
 * Remembers the last FCM token so a successful registration is not repeated on
 * every app start and a token obtained while logged out can be sent later.
 */
@Singleton
class PushTokenStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val enabled = context.pushDataStore.data.map { it[ENABLED_KEY] ?: true }

    suspend fun setEnabled(value: Boolean) {
        context.pushDataStore.edit { it[ENABLED_KEY] = value }
    }
    suspend fun save(token: String) {
        context.pushDataStore.edit { prefs -> prefs[TOKEN_KEY] = token }
    }

    suspend fun read(): String? = context.pushDataStore.data.first()[TOKEN_KEY]

    suspend fun clear() {
        context.pushDataStore.edit { prefs -> prefs.remove(TOKEN_KEY) }
    }

    private companion object {
        val TOKEN_KEY = stringPreferencesKey("fcm_token")
        val ENABLED_KEY = booleanPreferencesKey("notifications_enabled")
    }
}
