package com.ecosoft.app.data.municipal

import com.ecosoft.app.BuildConfig
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.core.network.MunicipalApi
import com.ecosoft.app.core.network.dto.ChangeStatusRequest
import com.ecosoft.app.core.network.dto.CreateZoneCenter
import com.ecosoft.app.core.network.dto.CreateZoneRequest
import com.ecosoft.app.core.network.dto.UpdateZoneRequest
import com.ecosoft.app.core.network.dto.toDomain
import com.ecosoft.app.core.network.dto.toMutation
import com.ecosoft.app.core.network.dto.toReportDetail
import com.ecosoft.app.core.network.dto.toReportSummary
import com.ecosoft.app.data.auth.AuthRepositoryImpl
import com.ecosoft.app.domain.model.MunicipalFilters
import com.ecosoft.app.domain.model.Priority
import com.ecosoft.app.domain.model.PrioritizedPage
import com.ecosoft.app.domain.model.ReportDetail
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.domain.model.SensitiveZone
import com.ecosoft.app.domain.model.ZoneMutation
import com.ecosoft.app.domain.repository.MunicipalRepository
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import retrofit2.Response

@Singleton
class MunicipalRepositoryImpl @Inject constructor(
    private val api: MunicipalApi,
) : MunicipalRepository {

    override suspend fun prioritized(
        filters: MunicipalFilters,
        page: Int,
        pageSize: Int,
    ): PrioritizedPage = withErrorMapping {
        val body = requireBody(
            api.prioritized(
                priority = filters.priorities.toWire().takeIf { it.isNotEmpty() },
                status = filters.statuses.toWireStatuses().takeIf { it.isNotEmpty() },
                categoryId = filters.categoryId,
                stream = filters.streams.takeIf { it.isNotEmpty() }?.joinToString(","),
                from = filters.fromEpochMs?.let { Instant.ofEpochMilli(it).toString() },
                to = filters.toEpochMs?.let { Instant.ofEpochMilli(it).toString() },
                zoneId = filters.zoneId,
                page = page,
                pageSize = pageSize,
            ),
        )
        PrioritizedPage(
            items = body.items.map { it.toReportSummary(::mediaUrl) },
            counts = body.counts.toDomain(),
            page = body.page,
            pageSize = body.pageSize,
            total = body.total,
        )
    }

    override suspend fun changeStatus(
        reportId: String,
        status: ReportStatus,
        expectedStatus: ReportStatus,
        note: String?,
    ): ReportDetail = withErrorMapping {
        val body = requireBody(
            api.changeStatus(
                reportId = reportId,
                body = ChangeStatusRequest(
                    status = status.toWire(),
                    expectedStatus = expectedStatus.toWire(),
                    note = note?.takeIf { it.isNotBlank() },
                ),
            ),
        )
        body.toReportDetail(::mediaUrl)
    }

    override suspend fun assignedDistrictName(): String? = withErrorMapping {
        requireBody(api.districts()).singleOrNull()?.municipality
    }

    override suspend fun zones(): List<SensitiveZone> = withErrorMapping {
        requireBody(api.zones(geometry = false)).map { it.toDomain() }
    }

    override suspend fun zonesIn(bbox: String): List<SensitiveZone> = withErrorMapping {
        requireBody(api.zones(bbox)).map { it.toDomain() }
    }

    override suspend fun createZone(
        name: String,
        type: String,
        latitude: Double,
        longitude: Double,
        radiusM: Int,
    ): ZoneMutation = withErrorMapping {
        requireBody(
            api.createZone(
                CreateZoneRequest(
                    name = name,
                    type = type,
                    center = CreateZoneCenter(latitude, longitude),
                    radiusM = radiusM,
                ),
            ),
        ).toMutation()
    }

    override suspend fun updateZone(
        zoneId: String,
        name: String,
        type: String,
        latitude: Double,
        longitude: Double,
        radiusM: Int,
    ): ZoneMutation = withErrorMapping {
        requireBody(
            api.updateZone(
                zoneId,
                UpdateZoneRequest(
                    name = name,
                    type = type,
                    center = CreateZoneCenter(latitude, longitude),
                    radiusM = radiusM,
                ),
            ),
        ).toMutation()
    }

    override suspend fun deactivateZone(zoneId: String): ZoneMutation = withErrorMapping {
        requireBody(api.deactivateZone(zoneId)).toMutation()
    }

    private fun mediaUrl(path: String?): String? {
        if (path.isNullOrBlank()) return null
        if (path.startsWith("http")) return path
        val host = BuildConfig.BASE_URL.removeSuffix("/v1").removeSuffix("/")
        return host + path
    }

    private fun <T : Any> requireBody(response: Response<T>): T {
        if (!response.isSuccessful) throw AuthRepositoryImpl.toDomainError(response)
        return response.body() ?: throw DomainError.Server(response.code(), "Respuesta vacía")
    }

    private suspend fun <T> withErrorMapping(block: suspend () -> T): T =
        runCatching { block() }.getOrElse { error ->
            throw when (error) {
                is DomainError -> error
                is IOException -> DomainError.Network
                else -> DomainError.Unexpected(error)
            }
        }
}

private fun Set<Priority>.toWire(): String = joinToString(",") { priority ->
    when (priority) {
        Priority.HIGH -> "alta"
        Priority.MEDIUM -> "media"
        Priority.LOW -> "baja"
    }
}

private fun Set<ReportStatus>.toWireStatuses(): String =
    joinToString(",") { it.toWire() }

fun ReportStatus.toWire(): String = when (this) {
    ReportStatus.PENDING -> "pendiente"
    ReportStatus.IN_ATTENTION -> "en_atencion"
    ReportStatus.RESOLVED -> "resuelto"
}
