package com.ecosoft.app.ui.municipal

import androidx.lifecycle.SavedStateHandle
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.domain.model.CategoryRef
import com.ecosoft.app.domain.model.GeoPoint
import com.ecosoft.app.domain.model.InboxCounts
import com.ecosoft.app.domain.model.MunicipalFilters
import com.ecosoft.app.domain.model.NearestZone
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.PrioritizedPage
import com.ecosoft.app.domain.model.ReportDetail
import com.ecosoft.app.domain.model.ReportPage
import com.ecosoft.app.domain.model.ReportQueryResult
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.domain.map.MapViewport
import com.ecosoft.app.domain.model.SensitiveZone
import com.ecosoft.app.domain.model.Severity
import com.ecosoft.app.domain.model.StatusEvent
import com.ecosoft.app.domain.model.StreamInfo
import com.ecosoft.app.domain.model.ZoneMutation
import com.ecosoft.app.domain.repository.CatalogRepository
import com.ecosoft.app.domain.repository.MunicipalRepository
import com.ecosoft.app.domain.repository.ReportsQueryRepository
import com.ecosoft.app.domain.repository.Catalog
import com.ecosoft.app.ui.zones.ZonesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MunicipalViewModelsTest {

    private val dispatcher = StandardTestDispatcher()

    private fun summary(id: String, status: ReportStatus = ReportStatus.PENDING) = ReportSummary(
        id = id,
        thumbUrl = null,
        category = CategoryRef(
            1,
            "peligrosos",
            "Residuos peligrosos",
            "warning",
            StreamInfo("peligroso", "Peligrosos", "rojo", "stream-red"),
        ),
        priority = Priority.HIGH,
        priorityScore = 82.0,
        status = status,
        location = GeoPoint(4.711, -74.072, null, 0),
        capturedAtEpochMs = 1_760_000_000_000,
        activeCount = 3,
        distanceToNearestZoneM = 120.0,
        nearestZone = NearestZone("z1", "Colegio San José", "colegio", 120.0),
    )

    private fun detail(id: String, status: ReportStatus = ReportStatus.PENDING) = ReportDetail(
        id = id,
        category = summary(id).category,
        imageUrl = null,
        thumbUrl = null,
        location = GeoPoint(4.711, -74.072, null, 0),
        capturedAtEpochMs = 1_760_000_000_000,
        createdAtEpochMs = 1_760_000_000_000,
        severity = Severity.HIGH,
        status = status,
        priority = Priority.HIGH,
        priorityScore = 82.0,
        activeCount = 3,
        clusterRadiusM = 75,
        aiLabels = emptyList(),
        aiSuggested = false,
        notes = "Frente al parque",
        timeline = listOf(
            StatusEvent(status, null, null, 1_760_000_000_000),
        ),
    )

    private inner class FakeMunicipal(
        var page: PrioritizedPage = PrioritizedPage(emptyList(), InboxCounts(), 1, 20, 0),
        var zones: MutableList<SensitiveZone> = mutableListOf(),
        var conflict: Boolean = false,
        var estimated: Int = 12,
    ) : MunicipalRepository {
        var lastFilters: MunicipalFilters? = null
        var lastPage = 0
        var calls = 0
        var statusCalls = 0

        override suspend fun prioritized(
            filters: MunicipalFilters,
            page: Int,
            pageSize: Int,
        ): PrioritizedPage {
            calls += 1
            lastFilters = filters
            lastPage = page
            return this.page.copy(page = page)
        }

        override suspend fun changeStatus(
            reportId: String,
            status: ReportStatus,
            expectedStatus: ReportStatus,
            note: String?,
        ): ReportDetail {
            statusCalls += 1
            if (conflict) throw DomainError.Api("STATUS_CONFLICT", "stale")
            return detail(reportId, status)
        }

        override suspend fun zones(): List<SensitiveZone> = zones

        override suspend fun createZone(
            name: String,
            type: String,
            latitude: Double,
            longitude: Double,
            radiusM: Int,
        ): ZoneMutation {
            val zone = SensitiveZone(
                id = "new",
                name = name,
                type = type,
                latitude = latitude,
                longitude = longitude,
                radiusM = radiusM,
                weight = SensitiveZone.weightFor(type),
                isActive = true,
            )
            zones = (zones + zone).toMutableList()
            return ZoneMutation(zone, estimated)
        }

        override suspend fun updateZone(
            zoneId: String,
            name: String,
            type: String,
            latitude: Double,
            longitude: Double,
            radiusM: Int,
        ): ZoneMutation = ZoneMutation(
            zones.first { it.id == zoneId }.copy(name = name, type = type, radiusM = radiusM),
            estimated,
        )

        override suspend fun deactivateZone(zoneId: String): ZoneMutation {
            val zone = zones.first { it.id == zoneId }.copy(isActive = false)
            zones = zones.map { if (it.id == zoneId) zone else it }.toMutableList()
            return ZoneMutation(zone, estimated)
        }
    }

    private class FakeCatalog : CatalogRepository {
        override suspend fun load(): Catalog = Catalog(emptyList(), emptyList(), false)
    }

    private class FakeReports(private val detail: ReportDetail) : ReportsQueryRepository {
        override suspend fun mapReports(bbox: String, priorities: Set<Priority>, pageSize: Int) =
            ReportQueryResult(emptyList(), 0, false)

        override suspend fun myReports(page: Int, pageSize: Int) =
            ReportPage(emptyList(), page, pageSize, 0)

        override suspend fun detail(reportId: String): ReportDetail = detail
        override suspend fun correctCategory(reportId: String, categoryId: Int, expectedCategoryId: Int): ReportDetail =
            error("Correction is not used in municipal tests")

        override fun mediaUrl(path: String?): String? = path
    }

    private fun inboxViewModel(repo: FakeMunicipal, savedState: SavedStateHandle = SavedStateHandle()) =
        MunicipalInboxViewModel(repo, FakeCatalog(), savedState)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `inbox starts with active statuses and loads the first page`() {
        val repo = FakeMunicipal(
            page = PrioritizedPage(listOf(summary("a"), summary("b")), InboxCounts(2, 0, 0, 2, 0, 0), 1, 20, 2),
        )
        val vm = inboxViewModel(repo)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            setOf(ReportStatus.PENDING, ReportStatus.IN_ATTENTION),
            repo.lastFilters?.statuses,
        )
        assertEquals(1, repo.lastPage)
        assertEquals(2, vm.state.value.items.size)
        assertEquals(2, vm.state.value.counts.high)
        assertTrue(vm.state.value.endReached)
    }

    @Test
    fun `returning to the inbox replaces stale statuses and counts`() {
        val repo = FakeMunicipal(
            page = PrioritizedPage(listOf(summary("a")), InboxCounts(pending = 1), 1, 20, 1),
        )
        val vm = inboxViewModel(repo)
        dispatcher.scheduler.advanceUntilIdle()
        repo.page = PrioritizedPage(
            listOf(summary("a", ReportStatus.IN_ATTENTION)), InboxCounts(inAttention = 1), 1, 20, 1,
        )
        vm.refreshOnResume()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(ReportStatus.IN_ATTENTION, vm.state.value.items.single().status)
        assertEquals(0, vm.state.value.counts.pending)
        assertEquals(1, vm.state.value.counts.inAttention)
    }

    @Test
    fun `inbox pagination appends without duplicates`() {
        val repo = FakeMunicipal(
            page = PrioritizedPage(listOf(summary("a"), summary("b")), InboxCounts(), 1, 2, 3),
        )
        val vm = inboxViewModel(repo)
        dispatcher.scheduler.advanceUntilIdle()
        repo.page = PrioritizedPage(listOf(summary("b"), summary("c")), InboxCounts(), 2, 2, 3)
        vm.loadMore()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(listOf("a", "b", "c"), vm.state.value.items.map { it.id })
        assertEquals(2, repo.lastPage)
        assertTrue(vm.state.value.endReached)
    }

    @Test
    fun `inbox filters are persisted and applied`() {
        val repo = FakeMunicipal(page = PrioritizedPage(emptyList(), InboxCounts(), 1, 20, 0))
        val saved = SavedStateHandle()
        val vm = inboxViewModel(repo, saved)
        dispatcher.scheduler.advanceUntilIdle()

        vm.applyFilters(
            MunicipalFilters(
                priorities = setOf(Priority.HIGH),
                statuses = emptySet(),
                streams = setOf("peligroso"),
                zoneId = "z1",
            ),
        )
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(setOf(Priority.HIGH), repo.lastFilters?.priorities)
        assertTrue(repo.lastFilters?.statuses?.isEmpty() == true)
        assertEquals("peligroso", repo.lastFilters?.streams?.single())
        assertEquals("z1", repo.lastFilters?.zoneId)
        assertEquals("alta", saved.get<String>("inbox.priorities"))
        assertEquals("", saved.get<String>("inbox.statuses"))
    }

    @Test
    fun `municipal status change returns the fresh timeline`() {
        val repo = FakeMunicipal()
        val vm = MunicipalReportDetailViewModel(
            SavedStateHandle(mapOf("reportId" to "r1")),
            FakeReports(detail("r1")),
            repo,
        )
        dispatcher.scheduler.advanceUntilIdle()

        vm.changeStatus(ReportStatus.IN_ATTENTION, null)
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(ReportStatus.IN_ATTENTION, vm.state.value.detail?.status)
        assertEquals("Estado actualizado a En atención.", vm.state.value.message)
        assertEquals(1, repo.statusCalls)
    }

    @Test
    fun `stale status reloads and explains the conflict`() {
        val repo = FakeMunicipal(conflict = true)
        val vm = MunicipalReportDetailViewModel(
            SavedStateHandle(mapOf("reportId" to "r1")),
            FakeReports(detail("r1")),
            repo,
        )
        dispatcher.scheduler.advanceUntilIdle()

        vm.changeStatus(ReportStatus.RESOLVED, "Listo")
        dispatcher.scheduler.advanceUntilIdle()

        assertTrue(vm.state.value.message!!.contains("Alguien más actualizó"))
        assertNotNull(vm.state.value.detail)
    }

    @Test
    fun `allowed transitions match the status machine`() {
        assertEquals(
            listOf("Iniciar atención"),
            MunicipalReportDetailViewModel.transitions(ReportStatus.PENDING).map { it.label },
        )
        assertEquals(
            listOf("Finalizar reporte", "Devolver a pendiente"),
            MunicipalReportDetailViewModel.transitions(ReportStatus.IN_ATTENTION).map { it.label },
        )
        assertTrue(MunicipalReportDetailViewModel.transitions(ReportStatus.RESOLVED).single().requiresNote)
        assertTrue(MunicipalReportDetailViewModel.transitions(ReportStatus.IN_ATTENTION).first().requiresNote)
    }

    @Test
    fun `zone creation reports the recompute estimate`() {
        val repo = FakeMunicipal(estimated = 12)
        val vm = ZonesViewModel(repo)
        vm.updateViewport(MapViewport(north = 4.73, south = 4.69, east = -73.98, west = -74.10, zoom = 15f))
        dispatcher.scheduler.advanceUntilIdle()

        vm.startCreate(4.711, -74.072)
        vm.updateForm { it.copy(name = "Colegio San José", radiusM = 100) }
        vm.save()
        dispatcher.scheduler.advanceUntilIdle()

        val message = vm.state.value.message
        assertTrue(message!!.contains("12"))
        assertEquals(1, vm.state.value.zones.size)
        assertEquals("new", vm.state.value.zones.single().id)
    }

    @Test
    fun `deactivating a zone asks for confirmation and updates the list`() {
        val zone = SensitiveZone(
            id = "z1",
            name = "Humedal",
            type = SensitiveZone.TYPE_WATER,
            latitude = 4.7,
            longitude = -74.0,
            radiusM = 200,
            weight = 1.0,
            isActive = true,
        )
        val repo = FakeMunicipal(zones = mutableListOf(zone))
        val vm = ZonesViewModel(repo)
        vm.updateViewport(MapViewport(north = 4.73, south = 4.69, east = -73.98, west = -74.10, zoom = 15f))
        dispatcher.scheduler.advanceUntilIdle()

        vm.askDeactivate(zone)
        assertNotNull(vm.state.value.confirmDeactivate)
        vm.deactivate()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(false, vm.state.value.zones.single().isActive)
        assertTrue(vm.state.value.message!!.contains("Zona desactivada"))
    }
}
