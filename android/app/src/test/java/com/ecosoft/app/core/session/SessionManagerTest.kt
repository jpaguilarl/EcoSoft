package com.ecosoft.app.core.session

import com.ecosoft.app.domain.model.SessionState
import com.ecosoft.app.domain.model.UserRole
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeSessionStore : SessionStore {
    var refresh: String? = null
    var profile: String? = null

    override suspend fun readRefreshToken(): String? = refresh
    override suspend fun writeRefreshToken(rawToken: String) { refresh = rawToken }
    override suspend fun readCachedProfile(): String? = profile
    override suspend fun writeCachedProfile(json: String) { profile = json }
    override suspend fun clear() { refresh = null; profile = null }
}

class SessionManagerTest {

    private val profileJson =
        """{"id":"u1","email":"ana@example.com","displayName":"Ana","role":"citizen"}"""

    @Test
    fun `restore with no session goes to unauthenticated`() = runTest {
        val manager = SessionManager(FakeSessionStore())
        manager.restore()
        assertEquals(SessionState.Unauthenticated, manager.state.value)
        assertNull(manager.currentUser.value)
        assertNull(manager.accessTokenOrNull)
    }

    @Test
    fun `restore with refresh plus cached profile is authenticated offline`() = runTest {
        val store = FakeSessionStore().apply {
            refresh = "raw-refresh"
            profile = profileJson
        }
        val manager = SessionManager(store)
        manager.restore()
        val state = manager.state.value
        assertTrue(state is SessionState.Authenticated)
        assertEquals(UserRole.CITIZEN, (state as SessionState.Authenticated).user.role)
        assertEquals("Ana", manager.currentUser.value?.displayName)
        assertNull(manager.accessTokenOrNull) // never restored from disk
    }

    @Test
    fun `restore with corrupt profile falls back to unauthenticated`() = runTest {
        val store = FakeSessionStore().apply {
            refresh = "raw-refresh"
            profile = "{not-json"
        }
        val manager = SessionManager(store)
        manager.restore()
        assertEquals(SessionState.Unauthenticated, manager.state.value)
        assertNull(store.refresh) // store was cleaned
    }

    @Test
    fun `onSessionPayload stores refresh and emits authenticated`() = runTest {
        val store = FakeSessionStore()
        val manager = SessionManager(store)
        manager.onSessionPayload("access", "raw-refresh", user(), profileJson)
        assertEquals("raw-refresh", store.refresh)
        assertEquals("access", manager.accessTokenOrNull)
        assertEquals("Ana", manager.currentUser.value?.displayName)
    }

    @Test
    fun `cacheProfile updates the user without touching tokens`() = runTest {
        val store = FakeSessionStore()
        val manager = SessionManager(store)
        manager.onSessionPayload("access", "raw", user(), profileJson)
        manager.cacheProfile(user().copy(displayName = "Ana Editada"))
        assertEquals("Ana Editada", manager.currentUser.value?.displayName)
        assertEquals("raw", store.refresh)
        assertTrue(store.profile.orEmpty().contains("Ana Editada"))
    }

    @Test
    fun `a late refresh or profile response cannot replace another account`() = runTest {
        val store = FakeSessionStore()
        val manager = SessionManager(store)
        val otherUser = user().copy(id = "u2", email = "maria@example.com", displayName = "María")
        manager.onSessionPayload("old-access", "old-refresh", user(), profileJson)
        manager.onSessionPayload("new-access", "new-refresh", otherUser, "{}")

        val applied = manager.onSessionPayload(
            "late-access", "late-refresh", user(), profileJson, expectedRefreshToken = "old-refresh",
        )
        manager.cacheProfile(user())
        manager.logout(expectedRefreshToken = "old-refresh")

        assertEquals(false, applied)
        assertEquals(otherUser, manager.currentUser.value)
        assertEquals("new-access", manager.accessTokenOrNull)
        assertEquals("new-refresh", store.refresh)
    }

    @Test
    fun `logout clears everything`() = runTest {
        val store = FakeSessionStore()
        val manager = SessionManager(store)
        manager.onSessionPayload("access", "raw", user(), profileJson)
        manager.logout()
        assertEquals(SessionState.Unauthenticated, manager.state.value)
        assertNull(store.refresh)
        assertNull(store.profile)
        assertNull(manager.accessTokenOrNull)
        assertNull(manager.currentUser.value)
    }

    @Test
    fun `pending report id is consumed once`() = runTest {
        val manager = SessionManager(FakeSessionStore())
        manager.pendingReportId = "r1"
        assertEquals("r1", manager.consumePendingReportId())
        assertNull(manager.consumePendingReportId())
    }

    @Test
    fun `deep-link events are one-shot and cleared by pending consumption`() = runTest {
        val manager = SessionManager(FakeSessionStore())
        assertNull(manager.deepLinkReport.value)

        manager.offerReportDeepLink("r2")
        assertEquals("r2", manager.deepLinkReport.value)
        assertEquals("r2", manager.pendingReportId)

        // After-login resolution consumes both, so the warm-app effect does
        // not navigate twice for the same link.
        assertEquals("r2", manager.consumePendingReportId())
        assertNull(manager.deepLinkReport.value)
        assertNull(manager.consumeDeepLinkEvent())

        manager.offerReportDeepLink("r3")
        assertEquals("r3", manager.consumeDeepLinkEvent())
        assertNull(manager.consumeDeepLinkEvent())
        // pendingReportId stays parked for the after-login flow.
        assertEquals("r3", manager.consumePendingReportId())
    }

    @Test
    fun `logout clears deep-link state`() = runTest {
        val manager = SessionManager(FakeSessionStore())
        manager.offerReportDeepLink("r4")
        manager.logout()
        assertNull(manager.consumeDeepLinkEvent())
        assertNull(manager.consumePendingReportId())
    }

    private fun user() = com.ecosoft.app.domain.model.User(
        id = "u1",
        email = "ana@example.com",
        displayName = "Ana",
        role = UserRole.CITIZEN,
    )
}
