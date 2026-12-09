package com.ecosoft.app.data.reports

import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.core.network.ReportApi
import com.ecosoft.app.core.network.dto.AiLabelDto
import com.ecosoft.app.core.network.dto.CreateReportRequest
import com.ecosoft.app.core.network.dto.UploadRequest
import com.ecosoft.app.core.network.dto.toCreated
import com.ecosoft.app.data.auth.AuthRepositoryImpl
import com.ecosoft.app.domain.model.ReportDraft
import com.ecosoft.app.domain.repository.ReportRepository
import com.ecosoft.app.domain.repository.SubmitOutcome
import java.io.File
import java.io.IOException
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody

/**
 * Implements the D3 upload flow: presigned URL, direct PUT to the object store
 * (no Authorization header: the signature authorizes it), then the idempotent
 * POST /reports.
 */
@Singleton
class ReportRepositoryImpl @Inject constructor(
    private val api: ReportApi,
    @com.ecosoft.app.di.UploadHttpClient private val uploadClient: OkHttpClient,
) : ReportRepository {

    override suspend fun submit(draft: ReportDraft): SubmitOutcome = withContext(Dispatchers.IO) {
        val categoryId = draft.categoryId
            ?: return@withContext SubmitOutcome.NeedsReview("Elige el tipo de residuo")
        val latitude = draft.latitude
        val longitude = draft.longitude
        if (latitude == null || longitude == null) {
            return@withContext SubmitOutcome.NeedsReview("Necesitamos tu ubicación")
        }
        val file = File(draft.imagePath)
        if (!file.exists()) {
            return@withContext SubmitOutcome.NeedsReview("La foto del borrador ya no está disponible")
        }

        try {
            val uploadResponse = api.requestUpload(
                UploadRequest(contentType = "image/jpeg", sizeBytes = file.length()),
            )
            if (!uploadResponse.isSuccessful) {
                return@withContext mapApiError(uploadResponse)
            }
            val presigned = uploadResponse.body()
                ?: return@withContext SubmitOutcome.Queued("Respuesta de subida vacía")

            val request = Request.Builder()
                .url(presigned.uploadUrl)
                .method(
                    presigned.method,
                    file.asRequestBody("image/jpeg".toMediaType()),
                )
                .apply { presigned.headers.forEach { (name, value) -> header(name, value) } }
                .build()
            val upload = try {
                uploadClient.newCall(request).execute()
            } catch (_: IOException) {
                return@withContext SubmitOutcome.Queued("No se pudo conectar con el servicio de fotos. El reporte sigue guardado.")
            }
            upload.use { put ->
                if (!put.isSuccessful) {
                    return@withContext if (put.code in 400..499) {
                        SubmitOutcome.NeedsReview("No pudimos subir la foto. Intenta de nuevo.")
                    } else {
                        SubmitOutcome.Queued("El almacenamiento no está disponible")
                    }
                }
            }

            val response = api.createReport(
                CreateReportRequest(
                    clientUuid = draft.clientUuid,
                    categoryId = categoryId,
                    imageKey = presigned.key,
                    latitude = latitude,
                    longitude = longitude,
                    accuracyM = draft.accuracyM,
                    capturedAt = Instant.ofEpochMilli(draft.capturedAtEpochMs).toString(),
                    severity = draft.severity.ordinal + 1,
                    notes = draft.notes.takeIf { it.isNotBlank() },
                    aiLabels = draft.aiLabels.map { AiLabelDto(it.text, it.confidence) },
                    aiSuggested = draft.aiSuggested,
                ),
            )
            if (!response.isSuccessful) return@withContext mapApiError(response)
            val body = response.body()
                ?: return@withContext SubmitOutcome.Queued("Respuesta vacía del servidor")
            SubmitOutcome.Created(body.toCreated())
        } catch (error: DomainError) {
            mapDomainError(error)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: IOException) {
            SubmitOutcome.Queued("No pudimos conectar con EcoSoft. El reporte sigue guardado.")
        } catch (error: Exception) {
            SubmitOutcome.Queued("No pudimos enviar el reporte. Reintentaremos.")
        }
    }

    private fun mapApiError(response: retrofit2.Response<*>): SubmitOutcome {
        val error = AuthRepositoryImpl.toDomainError(response)
        return when (error) {
            is DomainError.Api -> when (error.code) {
                "VALIDATION_ERROR", "INVALID_IMAGE", "INVALID_IMAGE_KEY", "IMAGE_NOT_FOUND",
                "CATEGORY_INACTIVE" ->
                    SubmitOutcome.NeedsReview(error.detail ?: "Revisa los datos del reporte")
                "FORBIDDEN", "UNAUTHORIZED" ->
                    SubmitOutcome.AuthRequired("Tu sesión expiró. Inicia sesión de nuevo.")
                else -> SubmitOutcome.Queued(error.detail ?: "El servidor no respondió")
            }
            is DomainError.Network, is DomainError.Timeout ->
                SubmitOutcome.Queued("No pudimos conectar con EcoSoft. El reporte sigue guardado.")
            is DomainError.Server -> SubmitOutcome.Queued("El servicio no está disponible")
            is DomainError.Unexpected -> SubmitOutcome.Queued("Error inesperado al enviar")
        }
    }

    private fun mapDomainError(error: DomainError): SubmitOutcome = when (error) {
        is DomainError.Network, is DomainError.Timeout ->
            SubmitOutcome.Queued("No pudimos conectar con EcoSoft. El reporte sigue guardado.")
        is DomainError.Server -> SubmitOutcome.Queued("El servicio no está disponible")
        is DomainError.Api -> if (error.isSessionExpired) {
            SubmitOutcome.AuthRequired("Tu sesión expiró. Inicia sesión de nuevo.")
        } else {
            SubmitOutcome.Queued(error.detail ?: "No pudimos enviar el reporte")
        }
        is DomainError.Unexpected -> SubmitOutcome.Queued("Error inesperado al enviar")
    }
}
