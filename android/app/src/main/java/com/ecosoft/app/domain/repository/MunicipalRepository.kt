package com.ecosoft.app.domain.repository

import com.ecosoft.app.domain.model.MunicipalFilters
import com.ecosoft.app.domain.model.PrioritizedPage
import com.ecosoft.app.domain.model.ReportDetail
import com.ecosoft.app.domain.model.ReportStatus
import com.ecosoft.app.domain.model.SensitiveZone
import com.ecosoft.app.domain.model.ZoneMutation

/** Municipal console data (D7). */
interface MunicipalRepository {
    suspend fun prioritized(
        filters: MunicipalFilters,
        page: Int,
        pageSize: Int,
    ): PrioritizedPage

    suspend fun changeStatus(
        reportId: String,
        status: ReportStatus,
        expectedStatus: ReportStatus,
        note: String?,
    ): ReportDetail

    suspend fun zones(): List<SensitiveZone>
    suspend fun zonesIn(bbox: String): List<SensitiveZone> = zones()
    suspend fun assignedDistrictName(): String? = null
    suspend fun createZone(
        name: String,
        type: String,
        latitude: Double,
        longitude: Double,
        radiusM: Int,
    ): ZoneMutation
    suspend fun updateZone(
        zoneId: String,
        name: String,
        type: String,
        latitude: Double,
        longitude: Double,
        radiusM: Int,
    ): ZoneMutation
    suspend fun deactivateZone(zoneId: String): ZoneMutation
}
