package com.ecosoft.app.ui.common

import com.ecosoft.app.core.designsystem.component.EcoBottomDestination
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.navigation.Destinations

val CitizenDestinations = listOf(
    EcoBottomDestination(Destinations.CITIZEN_HOME, "Inicio", EcoIcons.Home),
    EcoBottomDestination(Destinations.CITIZEN_MAP, "Mapa", EcoIcons.Map),
    EcoBottomDestination(Destinations.MY_REPORTS, "Historial", EcoIcons.History),
    EcoBottomDestination(Destinations.CITIZEN_PROFILE, "Perfil", EcoIcons.Person),
)

val MunicipalDestinations = listOf(
    EcoBottomDestination(Destinations.MUNICIPAL_INBOX, "Inicio", EcoIcons.Home),
    EcoBottomDestination(Destinations.MUNICIPAL_MAP, "Mapa", EcoIcons.Map),
    EcoBottomDestination(Destinations.MUNICIPAL_PROFILE, "Perfil", EcoIcons.Person),
)
