package com.ecosoft.app.ui.auth

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import com.ecosoft.app.core.designsystem.component.EcoCard
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.EcoTopBar
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        EcoTopBar(
            title = "Política de privacidad",
            navigationIcon = EcoIcons.Back,
            onNavigationClick = onBack,
        )
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(EcoSpacing.page),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
        ) {
            PrivacySection(
                "Qué datos usa EcoSoft",
                "El nombre y el correo identifican tu cuenta. La fecha de nacimiento se utiliza durante el registro para comprobar la edad mínima. Al reportar, se guardan la foto, el punto en el mapa, el tipo de residuo, la severidad y tus observaciones.",
            )
            PrivacySection(
                "Cámara, ubicación y permisos",
                "La cámara sirve para tomar la foto que adjuntas. El permiso de ubicación centra el mapa y ayuda a señalar el incidente. Puedes denegarlo y marcar el punto manualmente. Evita incluir rostros, documentos o datos de otras personas en tus reportes.",
            )
            PrivacySection(
                "Quién puede ver un reporte",
                "Las personas con una sesión iniciada pueden ver la foto y el punto del reporte. Las observaciones y el historial de cambios están disponibles para quien lo creó y para personal municipal autorizado. El nombre y el correo de la cuenta no se muestran en el mapa.",
            )
            PrivacySection(
                "Asistente de residuos",
                "El asistente consulta el catálogo en el dispositivo y usa tu descripción para sugerir un tipo de residuo. La conversación se mantiene en el dispositivo.",
            )
            PrivacySection(
                "Cuenta y derechos",
                "Desde Perfil puedes consultar tu cuenta y solicitar su eliminación. La aplicación trata datos para permitir el acceso, tramitar reportes y comunicar cambios de estado. La Ley N.° 29733 reconoce derechos de acceso, rectificación, cancelación y oposición.",
            )
            EcoTextAction(
                text = "Consultar la Autoridad de Protección de Datos",
                onClick = { uriHandler.openUri("https://www.gob.pe/anpd") },
            )
        }
    }
}

@Composable
private fun PrivacySection(title: String, body: String) {
    EcoCard(modifier = Modifier.fillMaxWidth()) {
        Text(title, style = EcoType.titleMd, modifier = Modifier.padding(bottom = EcoSpacing.xs))
        Text(body, style = EcoType.bodyMd, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
