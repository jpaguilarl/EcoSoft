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
                "Usamos tu nombre y correo para identificar tu cuenta. El registro por correo verifica la fecha de nacimiento sin incorporarla al perfil. Al enviar un reporte se guardan la foto elegida, el punto o tramo confirmado, el material, tu valoración y las observaciones que incluyas.",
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
                "Sugerencias y borradores",
                "El etiquetado de la foto propone un material que puedes confirmar o corregir. Los borradores y sus fotografías quedan en el teléfono hasta que los envías o los descartas desde Reportes guardados.",
            )
            PrivacySection(
                "Cuenta y derechos",
                "Desde Perfil puedes corregir tu nombre o eliminar la cuenta. La eliminación desactiva el acceso y sustituye los datos de identificación de la cuenta. La evidencia del reporte puede seguir disponible para su atención. La Ley N.° 29733 reconoce los derechos de acceso, rectificación, cancelación y oposición.",
            )
            PrivacySection(
                "Servicios y avisos",
                "La API aloja cuentas y reportes en Render. Si eliges entrar con Google, EcoSoft recibe el perfil básico necesario para la sesión. Los avisos se consultan en la app. Cuando está habilitada la entrega al teléfono, Firebase Cloud Messaging utiliza un identificador del dispositivo para enviarlos.",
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
