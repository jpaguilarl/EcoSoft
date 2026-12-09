package com.ecosoft.app.data.push

import android.content.Context
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.ecosoft.app.core.session.SessionManager
import com.ecosoft.app.domain.model.SessionState
import com.ecosoft.app.domain.repository.NotificationsRepository
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.flow.first

/**
 * Registers/rotates the FCM token against the backend, driven by the session
 * state. Without Firebase (no google-services.json) it stays inert: the
 * in-app inbox keeps working.
 */
@Singleton
class PushRegistrar @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionManager: SessionManager,
    private val repository: Lazy<NotificationsRepository>,
    private val tokenStore: PushTokenStore,
) {
    private var lastSent: Pair<String, String>? = null

    suspend fun observe() {
        sessionManager.state.collect { state ->
            when (state) {
                is SessionState.Authenticated -> register(state.user.id)
                SessionState.Unauthenticated -> unregister()
                SessionState.Unknown -> Unit
            }
        }
    }

    /** Called by [EcoMessagingService] when Firebase rotates the token. */
    suspend fun onNewToken(token: String) {
        tokenStore.save(token)
        lastSent = null
        val user = sessionManager.currentUser.value ?: return
        register(user.id, force = true)
    }

    suspend fun setEnabled(enabled: Boolean) {
        tokenStore.setEnabled(enabled)
        if (enabled) sessionManager.currentUser.value?.let { register(it.id, force = true) }
        else unregister()
    }

    private suspend fun register(userId: String, force: Boolean = false) {
        if (!tokenStore.enabled.first()) return
        val token = currentToken() ?: return
        if (!force && lastSent?.let { it.first == userId && it.second == token } == true) return
        runCatching { repository.get().registerDevice(token) }
            .onSuccess {
                tokenStore.save(token)
                lastSent = userId to token
                Log.i(TAG, "push token registered")
            }
            .onFailure { error ->
                Log.w(TAG, "push token registration deferred: ${error.message}")
            }
    }

    private suspend fun unregister() {
        val token = tokenStore.read() ?: return
        runCatching { repository.get().deleteDevice(token) }
        tokenStore.clear()
        lastSent = null
    }

    private suspend fun currentToken(): String? {
        if (FirebaseApp.getApps(context).isEmpty()) return null
        return suspendCancellableCoroutine { continuation ->
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { token ->
                    continuation.resume(token)
                }
                .addOnFailureListener { error ->
                    Log.w(TAG, "fcm token unavailable: ${error.message}")
                    continuation.resume(null)
                }
        }
    }

    private companion object {
        const val TAG = "EcoPush"
    }
}
