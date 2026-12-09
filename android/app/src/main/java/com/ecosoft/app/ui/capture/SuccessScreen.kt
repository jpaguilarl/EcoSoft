package com.ecosoft.app.ui.capture

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoSecondaryButton
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoShape
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoTheme
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.domain.model.Priority

/**
 * Capture result (D4-T7): priority calculated by the server, or the queued
 * state when there is no connectivity (D6 will sync it).
 */
@Composable
fun SuccessScreen(
    priority: Priority,
    score: Double,
    categoryName: String,
    queued: Boolean,
    onBackHome: () -> Unit,
    onViewPending: () -> Unit,
) {
    val formattedScore = remember(score) {
        String.format(java.util.Locale.getDefault(), "%.1f", score)
    }

    // D8: first successful report is the right moment to ask for the Android
    // 13+ notification permission. Denied permission only disables push; the
    // in-app inbox keeps working.
    val context = LocalContext.current
    var askedPermission by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }
    LaunchedEffect(queued) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !askedPermission) {
            askedPermission = true
            val granted = ActivityCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!granted) {
                permissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(EcoSpacing.page),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(88.dp)
                .background(EcoTheme.colors.successContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (queued) EcoIcons.Schedule else EcoIcons.CheckCircle,
                contentDescription = if (queued) "Guardado pendiente" else "Reporte recibido",
                tint = EcoTheme.colors.onSuccessContainer,
                modifier = Modifier.size(44.dp),
            )
        }
        Spacer(Modifier.height(EcoSpacing.lg))
        Text(
            text = if (queued) "Pendiente de envío" else "¡Reporte recibido!",
            style = EcoType.headlineMd,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(EcoSpacing.sm))
        Text(
            text = if (queued) {
                "Guardamos tu reporte en el dispositivo. Reintentaremos el envío cuando EcoSoft esté disponible. Puedes revisar el estado en Reportes pendientes."
            } else {
                "EcoSoft recibió tu reporte. Puedes seguir su estado en Historial."
            },
            style = EcoType.bodyMd,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(EcoSpacing.lg))

        if (!queued) {
            Surface(
                shape = EcoShape.lg,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(EcoSpacing.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = categoryName,
                        style = EcoType.titleMd,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "Prioridad ${priority.label.lowercase()} · $formattedScore puntos",
                        style = EcoType.bodySm,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(EcoSpacing.xl))
        }

        EcoPrimaryButton(text = "Volver al inicio", onClick = onBackHome, fullWidth = true)
        if (queued) {
            Spacer(Modifier.height(EcoSpacing.sm))
            EcoSecondaryButton(text = "Ver pendientes", onClick = onViewPending, fullWidth = true)
        }
    }
}
