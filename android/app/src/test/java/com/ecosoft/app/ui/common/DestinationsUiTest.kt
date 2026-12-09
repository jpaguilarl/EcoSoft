package com.ecosoft.app.ui.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationsUiTest {
    @Test
    fun `bottom bars expose unique destinations`() {
        assertEquals(listOf("Inicio", "Mapa", "Historial", "Perfil"), CitizenDestinations.map { it.label })
        assertEquals(listOf("Inicio", "Mapa", "Perfil"), MunicipalDestinations.map { it.label })
        listOf(CitizenDestinations, MunicipalDestinations).forEach { destinations ->
            assertEquals(destinations.size, destinations.map { it.route }.toSet().size)
            assertTrue(destinations.all { it.label.isNotBlank() })
        }
    }
}
