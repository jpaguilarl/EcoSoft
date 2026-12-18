package com.ecosoft.app.ui.common

import com.ecosoft.app.core.navigation.Destinations
import com.ecosoft.app.domain.model.UserRole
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

    @Test
    fun `report notifications open the screen for the authenticated role`() {
        assertEquals("reports/one", Destinations.notificationReport("one", UserRole.CITIZEN))
        assertEquals("municipal/reports/one", Destinations.notificationReport("one", UserRole.MUNICIPAL))
        assertEquals("municipal/reports/one", Destinations.notificationReport("one", UserRole.ADMIN))
    }
}
