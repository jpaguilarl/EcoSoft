package com.ecosoft.app.ui.splash

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ecosoft.app.core.designsystem.component.EcoLogo

/**
 * Minimal splash (D2-T11): paints the brand surface while the persisted
 * session is decrypted. Network calls are deliberately avoided here.
 */
@Composable
fun SplashScreen(
    onRestore: () -> Unit,
) {
    androidx.compose.runtime.LaunchedEffect(Unit) { onRestore() }
    Surface(color = MaterialTheme.colorScheme.surface, modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                EcoLogo(Modifier.size(144.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp).semantics { contentDescription = "Cargando sesión" },
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
