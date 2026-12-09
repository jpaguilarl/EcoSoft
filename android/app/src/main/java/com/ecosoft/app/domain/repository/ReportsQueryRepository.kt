package com.ecosoft.app.domain.repository

import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.ReportDetail
import com.ecosoft.app.domain.model.ReportPage
import com.ecosoft.app.domain.model.ReportQueryResult
import com.ecosoft.app.domain.model.ReportStatus

/** Read-side API for the map, history and detail (D5). */
interface ReportsQueryRepository {
    suspend fun mapReports(
        bbox: String,
        priorities: Set<Priority>,
        pageSize: Int = 500,
    ): ReportQueryResult

    suspend fun myReports(page: Int, pageSize: Int = 20): ReportPage
    suspend fun myReports(page: Int, pageSize: Int, status: ReportStatus?): ReportPage =
        myReports(page, pageSize)

    suspend fun mapReports(bbox: String, priorities: Set<Priority>, pageSize: Int, filters: MapReportFilters): ReportQueryResult =
        mapReports(bbox, priorities, pageSize)

    suspend fun detail(reportId: String): ReportDetail

    /** Authenticated absolute URL for a `/v1/media/...` path. */
    fun mediaUrl(path: String?): String?
}

data class MapReportFilters(val status: ReportStatus? = null, val days: Long? = null, val zoneId: String? = null)

/** Priority list used by the map filters (wire values). */
fun Set<Priority>.toWireList(): String? =
    takeIf { it.isNotEmpty() && it.size < Priority.entries.size }
        ?.joinToString(",") { priority ->
            when (priority) {
                Priority.HIGH -> "alta"
                Priority.MEDIUM -> "media"
                Priority.LOW -> "baja"
            }
        }

fun ReportStatus.toWire(): String = when (this) {
    ReportStatus.PENDING -> "pendiente"
    ReportStatus.IN_ATTENTION -> "en_atencion"
    ReportStatus.RESOLVED -> "resuelto"
}
