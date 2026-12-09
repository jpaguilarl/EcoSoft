package com.ecosoft.app.data.reports

import com.ecosoft.app.BuildConfig
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.core.network.ReportApi
import com.ecosoft.app.core.network.dto.PageDto
import com.ecosoft.app.core.network.dto.ReportDetailDto
import com.ecosoft.app.core.network.dto.priorityToDomain
import com.ecosoft.app.core.network.dto.severityToDomain
import com.ecosoft.app.core.network.dto.statusToDomain
import com.ecosoft.app.core.network.dto.toDomain
import com.ecosoft.app.core.network.dto.toReportDetail
import com.ecosoft.app.core.network.dto.toReportSummary
import com.ecosoft.app.data.auth.AuthRepositoryImpl
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportDetail
import com.ecosoft.app.domain.model.ReportPage
import com.ecosoft.app.domain.model.ReportQueryResult
import com.ecosoft.app.domain.model.ReportSummary
import com.ecosoft.app.domain.model.StatusEvent
import com.ecosoft.app.domain.repository.ReportsQueryRepository
import com.ecosoft.app.domain.repository.MapReportFilters
import com.ecosoft.app.domain.repository.toWire
import com.ecosoft.app.domain.model.ReportStatus
import java.time.Instant
import java.time.temporal.ChronoUnit
import com.ecosoft.app.domain.repository.toWireList
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ReportsQueryRepositoryImpl @Inject constructor(
    private val api: ReportApi,
) : ReportsQueryRepository {

    override suspend fun mapReports(
        bbox: String,
        priorities: Set<Priority>,
        pageSize: Int,
    ): ReportQueryResult = mapReports(bbox, priorities, pageSize, MapReportFilters())

    override suspend fun mapReports(
        bbox: String, priorities: Set<Priority>, pageSize: Int, filters: MapReportFilters,
    ): ReportQueryResult = withErrorMapping {
        val from = filters.days?.let { Instant.now().minus(it, ChronoUnit.DAYS).toString() }
        // The API caps pageSize at 100; the map wants up to 500 pins, so walk
        // up to five pages (only the first request happens in normal viewports).
        val maxResults = pageSize.coerceIn(1, MAP_MAX_RESULTS)
        val first = requireBody(
            api.listReports(
                bbox = bbox,
                priority = priorities.toWireList(),
                sort = "priority",
                page = 1,
                pageSize = MAP_PAGE_SIZE,
                status = filters.status?.toWire(), from = from, zoneId = filters.zoneId,
            ),
        )
        val items = first.items.toMutableList()
        var page = first.page
        while (items.size < minOf(first.total, maxResults) && page < MAP_MAX_PAGES) {
            page += 1
            val next = requireBody(
                api.listReports(
                    bbox = bbox,
                    priority = priorities.toWireList(),
                    sort = "priority",
                    page = page,
                    pageSize = MAP_PAGE_SIZE,
                    status = filters.status?.toWire(), from = from, zoneId = filters.zoneId,
                ),
            )
            if (next.items.isEmpty()) break
            items += next.items
        }
        ReportQueryResult(
            reports = items.distinctBy { it.id }.map { it.toReportSummary(::mediaUrl) },
            total = first.total,
            tooMany = first.total > maxResults,
        )
    }

    override suspend fun myReports(page: Int, pageSize: Int): ReportPage = myReports(page, pageSize, null)

    override suspend fun myReports(page: Int, pageSize: Int, status: ReportStatus?): ReportPage = withErrorMapping {
        val response = api.myReports(page = page, pageSize = pageSize, status = status?.toWire())
        val body = requireBody(response)
        ReportPage(
            items = body.items.map { it.toReportSummary(::mediaUrl) },
            page = body.page,
            pageSize = body.pageSize,
            total = body.total,
        )
    }

    override suspend fun detail(reportId: String): ReportDetail = withErrorMapping {
        val response = api.reportDetail(reportId)
        if (response.code() == 404) throw DomainError.Api("REPORT_NOT_FOUND", "Este reporte ya no está disponible")
        requireBody(response).toReportDetail(::mediaUrl)
    }

    override fun mediaUrl(path: String?): String? {
        if (path.isNullOrBlank()) return null
        if (path.startsWith("http")) return path
        val host = BuildConfig.BASE_URL
            .removeSuffix("/v1")
            .removeSuffix("/")
        return host + path
    }

    private fun <T : Any> requireBody(response: retrofit2.Response<T>): T {
        if (!response.isSuccessful) throw AuthRepositoryImpl.toDomainError(response)
        return response.body() ?: throw DomainError.Server(response.code(), "Respuesta vacía")
    }

    private suspend fun <T> withErrorMapping(block: suspend () -> T): T =
        runCatching { block() }.getOrElse { error ->
            throw when (error) {
                is DomainError -> error
                is kotlinx.coroutines.CancellationException -> error
                is IOException -> DomainError.Network
                else -> DomainError.Unexpected(error)
            }
        }
}

private const val MAP_PAGE_SIZE = 100
private const val MAP_MAX_PAGES = 5
private const val MAP_MAX_RESULTS = MAP_PAGE_SIZE * MAP_MAX_PAGES
