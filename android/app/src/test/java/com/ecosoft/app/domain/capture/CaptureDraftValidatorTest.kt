package com.ecosoft.app.domain.capture

import com.ecosoft.app.domain.model.DraftStatus
import com.ecosoft.app.domain.model.ReportDraft
import com.ecosoft.app.domain.model.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptureDraftValidatorTest {

    private fun draft(
        categoryId: Int? = 1,
        latitude: Double? = 4.711,
        longitude: Double? = -74.0721,
        notes: String = "",
    ) = ReportDraft(
        clientUuid = "c1",
        imagePath = "/tmp/a.jpg",
        thumbPath = "/tmp/a_thumb.jpg",
        imageWidth = 1600,
        imageHeight = 1067,
        imageBytes = 100_000,
        latitude = latitude,
        longitude = longitude,
        accuracyM = 8f,
        capturedAtEpochMs = 0,
        categoryId = categoryId,
        categorySlug = "peligrosos",
        severity = Severity.HIGH,
        notes = notes,
        aiLabels = emptyList(),
        aiSuggested = false,
        status = DraftStatus.DRAFT,
    )

    @Test
    fun `valid draft has no error`() {
        assertNull(CaptureDraftValidator.firstError(draft()))
    }

    @Test
    fun `category is required`() {
        assertEquals("Elige el tipo de residuo", CaptureDraftValidator.firstError(draft(categoryId = null)))
    }

    @Test
    fun `location is required`() {
        assertEquals(
            "Marca en el mapa el lugar del reporte",
            CaptureDraftValidator.firstError(draft(latitude = null, longitude = null)),
        )
    }

    @Test
    fun `notes are capped at 280`() {
        assertNull(CaptureDraftValidator.validateNotes("x".repeat(280)))
        assertEquals("Máximo 280 caracteres", CaptureDraftValidator.validateNotes("x".repeat(281)))
    }

    @Test
    fun `first error follows field order`() {
        assertEquals(
            "Elige el tipo de residuo",
            CaptureDraftValidator.firstError(draft(categoryId = null, latitude = null, longitude = null)),
        )
    }
}
