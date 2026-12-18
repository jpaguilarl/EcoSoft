package com.ecosoft.app.core.network

import com.ecosoft.app.core.network.dto.ChangeStatusRequest
import com.ecosoft.app.core.network.dto.CreateZoneRequest
import com.ecosoft.app.core.network.dto.PrioritizedInboxDto
import com.ecosoft.app.core.network.dto.MunicipalDistrict
import com.ecosoft.app.core.network.dto.ReportDetailDto
import com.ecosoft.app.core.network.dto.UpdateZoneRequest
import com.ecosoft.app.core.network.dto.ZoneDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** Municipal console endpoints (D7): prioritized inbox, status and zones. */
interface MunicipalApi {
    @GET("reports/prioritized")
    suspend fun prioritized(
        @Query("priority") priority: String? = null,
        @Query("status") status: String? = null,
        @Query("categoryId") categoryId: Int? = null,
        @Query("stream") stream: String? = null,
        @Query("from") from: String? = null,
        @Query("to") to: String? = null,
        @Query("zoneId") zoneId: String? = null,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20,
    ): Response<PrioritizedInboxDto>

    @PATCH("reports/{id}/status")
    suspend fun changeStatus(
        @Path("id") reportId: String,
        @Body body: ChangeStatusRequest,
    ): Response<ReportDetailDto>

    @GET("municipal-districts")
    suspend fun districts(): Response<List<MunicipalDistrict>>

    @GET("zones")
    suspend fun zones(
        @Query("bbox") bbox: String? = null,
        @Query("geometry") geometry: Boolean? = null,
    ): Response<List<ZoneDto>>

    @POST("zones")
    suspend fun createZone(@Body body: CreateZoneRequest): Response<ZoneDto>

    @PATCH("zones/{id}")
    suspend fun updateZone(
        @Path("id") zoneId: String,
        @Body body: UpdateZoneRequest,
    ): Response<ZoneDto>

    @DELETE("zones/{id}")
    suspend fun deactivateZone(@Path("id") zoneId: String): Response<ZoneDto>
}
