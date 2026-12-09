package com.ecosoft.app.core.network

import com.ecosoft.app.core.network.dto.RefreshRequest
import com.ecosoft.app.core.network.dto.toDomain
import com.ecosoft.app.core.session.SessionManager
import com.ecosoft.app.core.session.SessionStore
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single-flight refresh on HTTP 401 (D2-T7):
 * 1. concurrent 401s wait on [mutex]; the first one refreshes,
 * 2. the new access token is stored in memory and the request retried once,
 * 3. any refresh failure clears the session and lets the 401 through, which
 *    drives navigation back to Login.
 */
@Singleton
class TokenAuthenticator @Inject constructor(
    private val sessionManager: SessionManager,
    private val sessionStore: SessionStore,
    private val baseUrlProvider: BaseUrlProvider,
) : Authenticator {

    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }

    /** Bare client without this authenticator to avoid recursion. */
    private val refreshClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.header(HEADER_SKIP_AUTH) != null) return null
        // Only the API host is refreshed; never foreign hosts.
        if (response.request.url.host != baseUrlProvider.host()) return null
        if (response.priorResponse?.code == 401) return null
        val owner = response.request.tag(AuthRequestOwner::class.java)?.id

        val fresh = runBlocking {
            mutex.withLock {
                if (owner != null && owner != sessionManager.currentUser.value?.id) return@withLock null
                val refreshToken = sessionStore.readRefreshToken() ?: return@withLock null
                // Another thread may have refreshed while we waited.
                val current = sessionManager.accessTokenOrNull
                if (current != null && current != response.request.header("Authorization")?.removePrefix("Bearer ")) {
                    return@runBlocking current
                }
                refreshBlocking(refreshToken)
            }
        } ?: return null

        return response.request.newBuilder()
            .header("Authorization", "Bearer $fresh")
            .build()
    }

    /** Returns the new access token, or null when the session must die. */
    private fun refreshBlocking(refreshToken: String): String? = runCatching {
        val body = json
            .encodeToString(RefreshRequest.serializer(), RefreshRequest(refreshToken))
            .toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
            .url(baseUrlProvider.refreshUrl())
            .header(HEADER_SKIP_AUTH, "1")
            .post(body)
            .build()
        refreshClient.newCall(request).execute().use { raw ->
            val payload = raw.body?.string().orEmpty()
            if (!raw.isSuccessful) {
                if (raw.code == 400 || raw.code == 401 || raw.code == 403) {
                    runBlocking { sessionManager.logout(expectedRefreshToken = refreshToken) }
                }
                return null
            }
            val session = json.decodeFromString(
                com.ecosoft.app.core.network.dto.AuthSessionDto.serializer(),
                payload,
            )
            val applied = runBlocking {
                sessionManager.onSessionPayload(
                    accessToken = session.accessToken,
                    refreshToken = session.refreshToken,
                    user = session.user.toDomain(),
                    profileJson = json.encodeToString(
                        com.ecosoft.app.core.network.dto.UserDto.serializer(),
                        session.user,
                    ),
                    expectedRefreshToken = refreshToken,
                )
            }
            session.accessToken.takeIf { applied }
        }
    }.getOrNull()
}

/** Exposes the pieces of BASE_URL the authenticator needs without Retrofit. */
interface BaseUrlProvider {
    fun refreshUrl(): String
    fun host(): String
}
