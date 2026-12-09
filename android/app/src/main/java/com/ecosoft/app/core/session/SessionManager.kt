package com.ecosoft.app.core.session

import com.ecosoft.app.domain.model.SessionState
import com.ecosoft.app.domain.model.User
import com.ecosoft.app.domain.model.UserRole
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Single source of truth for the session:
 * - the access token lives ONLY in memory ([accessRef]);
 * - the refresh token is persisted encrypted via [SessionStore];
 * - [state] drives the navigation shell.
 *
 * Threading: token rotation happens behind [mutex] so concurrent 401s refresh
 * exactly once; readers never block.
 */
class SessionManager(
    private val store: SessionStore,
) {
    private val _state = MutableStateFlow<SessionState>(SessionState.Unknown)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _currentUser = MutableStateFlow<User?>(null)

    /** Current user while authenticated; null otherwise. */
    val currentUser: StateFlow<User?> = _currentUser.asStateFlow()

    internal data class RequestCredentials(val userId: String?, val token: String?)
    private val accessRef = AtomicReference(RequestCredentials(null, null))
    private val mutex = Mutex()

    /** Report id carried over from a deep link received before login. */
    @Volatile
    var pendingReportId: String? = null

    private val _deepLinkReport = MutableStateFlow<String?>(null)

    /**
     * One-shot deep-link event for warm apps: set on every `onNewIntent`,
     * consumed by the navigation shell once a session exists.
     */
    val deepLinkReport: StateFlow<String?> = _deepLinkReport.asStateFlow()

    fun consumePendingReportId(): String? {
        val id = pendingReportId
        pendingReportId = null
        if (id != null) _deepLinkReport.value = null
        return id
    }

    /** Stores a deep link for after-login resolution AND warms apps right now. */
    fun offerReportDeepLink(reportId: String) {
        pendingReportId = reportId
        _deepLinkReport.value = reportId
    }

    fun consumeDeepLinkEvent(): String? {
        val id = _deepLinkReport.value
        _deepLinkReport.value = null
        return id
    }

    val accessTokenOrNull: String? get() = accessRef.get().token

    internal fun requestCredentials(): RequestCredentials = accessRef.get()

    /**
     * Reads the persisted session once at startup. A cached profile plus a
     * decryptable refresh token is enough to consider the session alive; the
     * network is not touched (offline-tolerant splash, D2-T11).
     */
    suspend fun restore() {
        if (_state.value !is SessionState.Unknown) return
        val refresh = store.readRefreshToken()
        val profileJson = store.readCachedProfile()
        val user = profileJson?.let(::parseProfile)
        if (refresh != null && user != null) {
            accessRef.set(RequestCredentials(user.id, null))
            _currentUser.value = user
            _state.value = SessionState.Authenticated(user)
        } else {
            store.clear()
            _currentUser.value = null
            _state.value = SessionState.Unauthenticated
        }
    }

    /** Swaps in a fresh access token after a silent refresh. */
    fun updateAccessToken(token: String) {
        accessRef.updateAndGet { it.copy(token = token) }
    }

    /** Called after register/login/google/refresh succeed. */
    suspend fun onSessionPayload(
        accessToken: String,
        refreshToken: String,
        user: User,
        profileJson: String,
        expectedRefreshToken: String? = null,
    ): Boolean =
        mutex.withLock {
            if (expectedRefreshToken != null && store.readRefreshToken() != expectedRefreshToken) {
                return@withLock false
            }
            store.writeRefreshToken(refreshToken)
            store.writeCachedProfile(profileJson)
            accessRef.set(RequestCredentials(user.id, accessToken))
            _currentUser.value = user
            _state.value = SessionState.Authenticated(user)
            true
        }

    /** Clears every credential and emits [SessionState.Unauthenticated]. */
    suspend fun logout(expectedRefreshToken: String? = null) {
        mutex.withLock {
            if (expectedRefreshToken != null && store.readRefreshToken() != expectedRefreshToken) {
                return@withLock
            }
            accessRef.set(RequestCredentials(null, null))
            pendingReportId = null
            _deepLinkReport.value = null
            store.clear()
            _currentUser.value = null
            _state.value = SessionState.Unauthenticated
        }
    }

    /**
     * Persists an updated profile after `GET/PATCH /me`, keeping the refresh
     * token and access token untouched.
     */
    suspend fun cacheProfile(user: User) {
        val json = kotlinx.serialization.json.Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
        val profileJson = json.encodeToString(
            ProfileWire.serializer(),
            ProfileWire(user.id, user.email, user.displayName, user.role.wire),
        )
        mutex.withLock {
            if (_currentUser.value?.id != user.id) return@withLock
            store.writeCachedProfile(profileJson)
            _currentUser.value = user
            if (_state.value is SessionState.Authenticated) {
                _state.value = SessionState.Authenticated(user)
            }
        }
    }

    private fun parseProfile(json: String): User? = runCatching {
        val adapter = ProfileParser.fromJson(json)
        User(
            id = adapter.id,
            email = adapter.email,
            displayName = adapter.displayName,
            role = UserRole.fromWire(adapter.role),
        )
    }.getOrNull()
}

/** Small indirection so the JSON decode stays testable without Android. */
internal object ProfileParser {
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    fun fromJson(raw: String): ProfileWire =
        json.decodeFromString(ProfileWire.serializer(), raw)
}

@kotlinx.serialization.Serializable
internal data class ProfileWire(
    val id: String,
    val email: String,
    val displayName: String,
    val role: String,
)
