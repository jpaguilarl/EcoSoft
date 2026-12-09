package com.ecosoft.app.core.network

import com.ecosoft.app.core.network.dto.CreateReportRequest
import com.ecosoft.app.core.network.dto.PageDto
import com.ecosoft.app.core.network.dto.ReportDetailDto
import com.ecosoft.app.core.network.dto.ReportDto
import com.ecosoft.app.core.network.dto.ReportSummaryDto
import com.ecosoft.app.core.network.dto.StatusEventDto
import com.ecosoft.app.core.network.dto.UploadRequest
import com.ecosoft.app.core.network.dto.UploadResponse
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

/** Report upload and creation endpoints (D3 contract frozen in the plan). */
interface ReportApi {
    @POST("uploads")
    suspend fun requestUpload(@Body body: UploadRequest): Response<UploadResponse>

    @POST("reports")
    suspend fun createReport(@Body body: CreateReportRequest): Response<ReportDto>

    @GET("reports")
    suspend fun listReports(
        @Query("bbox") bbox: String? = null,
        @Query("priority") priority: String? = null,
        @Query("status") status: String? = null,
        @Query("categoryId") categoryId: Int? = null,
        @Query("stream") stream: String? = null,
        @Query("mine") mine: Boolean? = null,
        @Query("sort") sort: String? = null,
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20,
        @Query("from") from: String? = null,
        @Query("zoneId") zoneId: String? = null,
    ): Response<PageDto<ReportSummaryDto>>

    @GET("reports/mine")
    suspend fun myReports(
        @Query("page") page: Int = 1,
        @Query("pageSize") pageSize: Int = 20,
        @Query("status") status: String? = null,
    ): Response<PageDto<ReportSummaryDto>>

    @GET("reports/{id}")
    suspend fun reportDetail(@Path("id") id: String): Response<ReportDetailDto>

    @GET("reports/{id}/history")
    suspend fun reportHistory(@Path("id") id: String): Response<List<StatusEventDto>>
}
