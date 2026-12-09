package com.ecosoft.app.ui.capture

import androidx.lifecycle.SavedStateHandle
import com.ecosoft.app.data.location.LocationProvider
import com.ecosoft.app.data.vision.ImageLabelerClient
import com.ecosoft.app.domain.model.CreatedReport
import com.ecosoft.app.domain.model.DetectedLabel
import com.ecosoft.app.domain.model.DraftStatus
import com.ecosoft.app.domain.model.GeoPoint
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportCategory
import com.ecosoft.app.domain.model.ReportDraft
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.domain.model.Severity
import com.ecosoft.app.domain.model.StreamInfo
import com.ecosoft.app.domain.repository.Catalog
import com.ecosoft.app.domain.repository.CatalogRepository
import com.ecosoft.app.domain.repository.DraftRepository
import com.ecosoft.app.domain.repository.ReportRepository
import com.ecosoft.app.domain.repository.SubmitOutcome
import java.util.concurrent.TimeoutException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConfirmReportViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private class FakeDrafts(var draft: ReportDraft?) : DraftRepository {
        val statuses = mutableListOf<Pair<String, DraftStatus>>()
        override suspend fun save(draft: ReportDraft) {
            this.draft = draft
        }
        override suspend fun find(clientUuid: String): ReportDraft? = draft
        override suspend fun latestDraft(): ReportDraft? = draft
        override suspend fun updateStatus(
            clientUuid: String,
            status: DraftStatus,
            serverReportId: String?,
            error: String?,
            errorCode: String?,
            attempts: Int,
            nextAttemptAtEpochMs: Long?,
        ) {
            statuses.add(clientUuid to status)
        }
        override fun observeQueue() = kotlinx.coroutines.flow.flowOf(emptyList<ReportDraft>())
        override fun observePendingCount() = kotlinx.coroutines.flow.flowOf(0)
        override suspend fun dueForSync(now: Long, limit: Int, maxAttempts: Int): List<ReportDraft> = emptyList()
        override suspend fun syncedOlderThan(before: Long): List<ReportDraft> = emptyList()
        override suspend fun resetForRetry(clientUuid: String) = Unit
        override suspend fun delete(clientUuid: String) = Unit
        override suspend fun all(): List<ReportDraft> = listOfNotNull(draft)
        override suspend fun pendingCount(): Int = 0
    }

    private class FakeSyncTrigger : com.ecosoft.app.data.sync.SyncTrigger {
        var enqueued = 0
        override fun enqueue() {
            enqueued += 1
        }
        override fun forceRun() {
            enqueued += 1
        }
    }

    private class FakeCatalog(private val catalog: Catalog?) : CatalogRepository {
        override suspend fun load(): Catalog = catalog ?: error("offline")
    }

    private class FakeLabeler(
        private val labels: List<DetectedLabel> = emptyList(),
        private val failure: Throwable? = null,
    ) : ImageLabelerClient {
        var closed = false
        override suspend fun label(filePath: String): List<DetectedLabel> {
            failure?.let { throw it }
            return labels
        }
        override fun close() {
            closed = true
        }
    }

    private class FakeLocation(var point: GeoPoint?) : LocationProvider {
        var calls = 0
        override suspend fun current(): GeoPoint? {
            calls += 1
            return point
        }
    }

    private class FakeReports(private val outcome: SubmitOutcome) : ReportRepository {
        var submitted: ReportDraft? = null
        override suspend fun submit(draft: ReportDraft): SubmitOutcome {
            submitted = draft
            return outcome
        }
    }

    private val categories = listOf(
        ReportCategory(
            id = 1,
            slug = "peligrosos",
            name = "Residuos peligrosos",
            description = "",
            examples = listOf("Pilas"),
            stream = StreamInfo("peligroso", "Peligrosos", "rojo", "stream-red"),
            iconKey = "warning",
            defaultSeverity = Severity.HIGH,
            typeWeight = 100,
            referencePriority = Priority.HIGH,
            handlingNote = "No lo mezcles.",
        ),
        ReportCategory(
            id = 12,
            slug = "papel",
            name = "Papel y cartón",
            description = "",
            examples = listOf("Periódico"),
            stream = StreamInfo("aprovechable", "Aprovechables", "verde", "stream-green"),
            iconKey = "description",
            defaultSeverity = Severity.LOW,
            typeWeight = 20,
            referencePriority = Priority.LOW,
            handlingNote = null,
        ),
    )
    private val catalog = Catalog(categories, emptyList(), fromCache = false)
    private val point = GeoPoint(4.711, -74.0721, 8.5f, 1_795_976_000_000)

    private fun draft() = ReportDraft(
        clientUuid = "c1",
        imagePath = "/tmp/a.jpg",
        thumbPath = "/tmp/a_thumb.jpg",
        imageWidth = 1600,
        imageHeight = 1067,
        imageBytes = 1000,
        latitude = null,
        longitude = null,
        accuracyM = null,
        capturedAtEpochMs = 1_795_976_000_000,
        categoryId = null,
        categorySlug = null,
        severity = Severity.MEDIUM,
        notes = "",
        aiLabels = emptyList(),
        aiSuggested = false,
        status = DraftStatus.DRAFT,
    )

    private val syncTrigger = FakeSyncTrigger()

    private fun viewModel(
        labels: FakeLabeler = FakeLabeler(listOf(DetectedLabel("battery", 0.9f))),
        location: LocationProvider = FakeLocation(point),
        reports: FakeReports = FakeReports(createdOutcome),
        drafts: FakeDrafts = FakeDrafts(draft()),
        catalogRepository: CatalogRepository = FakeCatalog(catalog),
    ) = ConfirmReportViewModel(
        SavedStateHandle(mapOf("draftId" to "c1")),
        drafts,
        catalogRepository,
        labels,
        location,
        reports,
        syncTrigger,
    )

    private val createdOutcome = SubmitOutcome.Created(
        CreatedReport(
            id = "r-1",
            status = ReportStatus.PENDING,
            priorityLevel = Priority.HIGH,
            priorityScore = 81.0,
            categoryName = "Residuos peligrosos",
            categorySlug = "peligrosos",
            streamCode = "peligroso",
            imageUrl = "/v1/media/x.jpg",
        ),
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `init loads draft, catalog, labels and location`() {
        val vm = viewModel()
        dispatcher.scheduler.advanceUntilIdle()
        val state = vm.state.value
        assertEquals("c1", state.draft?.clientUuid)
        assertEquals(2, state.catalog?.categories?.size)
        assertEquals(1, state.labels.size)
        assertEquals("peligrosos", state.suggestions.first().categorySlug)
        assertNotNull(state.location)
        assertFalse(state.loading)
        assertNull(state.locationError)
    }

    @Test
    fun `ml kit failure keeps the flow usable`() {
        val vm = viewModel(labels = FakeLabeler(failure = TimeoutException("3s")))
        dispatcher.scheduler.advanceUntilIdle()
        val state = vm.state.value
        assertTrue(state.aiUnavailable)
        assertTrue(state.suggestions.isEmpty())
        assertNotNull(state.location)
        assertNotNull(state.catalog)
    }

    @Test
    fun `location failure blocks submit and shows the message`() {
        val drafts = FakeDrafts(draft())
        val vm = viewModel(location = FakeLocation(null), drafts = drafts)
        dispatcher.scheduler.advanceUntilIdle()
        assertNull(vm.state.value.location)
        assertNotNull(vm.state.value.locationError)
        assertFalse(vm.state.value.canSubmit)
    }

    @Test
    fun `text assistant suggests a catalog category when the material is clear`() {
        val classify = { text: String -> com.ecosoft.app.ui.common.categoryFromDescription(text, categories) }
        assertEquals("papel", classify("Tengo una caja de cartón")?.slug)
        assertEquals("peligrosos", classify("Encontré pilas usadas")?.slug)
        assertNull(classify("Hay pilas y cartón"))
    }

    @Test
    fun `selecting a category without labels applies its default severity and persists`() {
        val drafts = FakeDrafts(draft())
        val vm = viewModel(labels = FakeLabeler(emptyList()), drafts = drafts)
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(vm.state.value.suggestions.isEmpty())
        vm.selectCategory(categories[1])
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(12, vm.state.value.draft?.categoryId)
        assertEquals(Severity.LOW, vm.state.value.draft?.severity)
        assertEquals(12, drafts.draft?.categoryId)
    }

    @Test
    fun `submit success marks the draft synced and exposes the created report`() {
        val drafts = FakeDrafts(draft().copy(categoryId = 1, categorySlug = "peligrosos"))
        val reports = FakeReports(createdOutcome)
        val vm = viewModel(drafts = drafts, reports = reports)
        dispatcher.scheduler.advanceUntilIdle()
        var created: CreatedReport? = null
        vm.submit(onCreated = { created = it }, onQueued = {})
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals("r-1", created?.id)
        assertTrue(drafts.statuses.contains("c1" to DraftStatus.SYNCING))
        assertTrue(drafts.statuses.contains("c1" to DraftStatus.SYNCED))
    }

    @Test
    fun `network failure marks the draft queued`() {
        val drafts = FakeDrafts(draft().copy(categoryId = 1, categorySlug = "peligrosos"))
        val vm = viewModel(
            drafts = drafts,
            reports = FakeReports(SubmitOutcome.Queued("Sin conexión")),
        )
        dispatcher.scheduler.advanceUntilIdle()
        var queued = false
        vm.submit(onCreated = {}, onQueued = { queued = true })
        dispatcher.scheduler.advanceUntilIdle()
        assertTrue(queued)
        assertEquals(1, syncTrigger.enqueued)
        assertTrue(vm.state.value.queued)
        assertTrue(drafts.statuses.contains("c1" to DraftStatus.QUEUED))
    }

    @Test
    fun `validation failure keeps the draft for review`() {
        val drafts = FakeDrafts(draft().copy(categoryId = 1, categorySlug = "peligrosos"))
        val vm = viewModel(
            drafts = drafts,
            reports = FakeReports(SubmitOutcome.NeedsReview("La imagen no es válida")),
        )
        dispatcher.scheduler.advanceUntilIdle()
        vm.submit(onCreated = {}, onQueued = {})
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals("La imagen no es válida", vm.state.value.formError)
        assertTrue(drafts.statuses.contains("c1" to DraftStatus.NEEDS_REVIEW))
    }

    @Test
    fun `submit without category does not call the repository`() {
        val reports = FakeReports(createdOutcome)
        val vm = viewModel(reports = reports)
        dispatcher.scheduler.advanceUntilIdle()
        vm.submit(onCreated = {}, onQueued = {})
        dispatcher.scheduler.advanceUntilIdle()
        assertNull(reports.submitted)
        assertEquals("Elige el tipo de residuo", vm.state.value.formError)
    }

    @Test
    fun `refresh location updates the draft coordinates and clears the error`() {
        val drafts = FakeDrafts(draft().copy(categoryId = 1, categorySlug = "peligrosos"))
        val location = FakeLocation(null)
        val vm = viewModel(drafts = drafts, location = location)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(1, location.calls)
        assertNotNull(vm.state.value.locationError)

        // The user grants the permission later and taps "Actualizar".
        location.point = point
        vm.refreshLocation()
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(2, location.calls)
        assertNull(vm.state.value.locationError)
        assertEquals(point.latitude, vm.state.value.draft?.latitude)
        assertEquals(point.longitude, vm.state.value.draft?.longitude)
        assertEquals(point.accuracyM, vm.state.value.draft?.accuracyM)
        assertTrue(vm.state.value.canSubmit)
    }

    @Test
    fun `a manual point is saved and sent even when GPS is unavailable`() {
        val drafts = FakeDrafts(draft())
        val reports = FakeReports(SubmitOutcome.Queued("Sin conexión"))
        val vm = viewModel(location = FakeLocation(null), drafts = drafts, reports = reports)
        dispatcher.scheduler.advanceUntilIdle()

        vm.selectLocation(-12.06, -77.08)
        vm.selectCategory(categories.first())
        vm.submit(onCreated = {}, onQueued = {})
        dispatcher.scheduler.advanceUntilIdle()

        assertEquals(-12.06, reports.submitted?.latitude)
        assertEquals(-77.08, reports.submitted?.longitude)
        assertNull(reports.submitted?.accuracyM)
        assertEquals(-77.08, drafts.draft?.longitude)
        assertTrue(drafts.statuses.contains("c1" to DraftStatus.QUEUED))

        val gps = FakeLocation(point)
        val reopened = viewModel(location = gps, drafts = drafts)
        dispatcher.scheduler.advanceUntilIdle()
        assertEquals(0, gps.calls)
        assertEquals(-77.08, reopened.state.value.draft?.longitude)
    }

    @Test
    fun `a manual point takes precedence over an in-flight GPS request`() {
        val pendingGps = CompletableDeferred<GeoPoint?>()
        val location = object : LocationProvider {
            override suspend fun current(): GeoPoint? = pendingGps.await()
        }
        val drafts = FakeDrafts(draft())
        val vm = viewModel(location = location, drafts = drafts)
        dispatcher.scheduler.runCurrent()
        assertTrue(vm.state.value.locationLoading)

        vm.selectLocation(-12.06, -77.08)
        pendingGps.complete(point)
        dispatcher.scheduler.advanceUntilIdle()

        assertFalse(vm.state.value.locationLoading)
        assertEquals(-77.08, vm.state.value.draft?.longitude)
        assertEquals(-77.08, drafts.draft?.longitude)
        assertNull(drafts.draft?.accuracyM)
    }
}
