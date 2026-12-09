package com.ecosoft.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ecosoft.app.core.designsystem.component.EcoLogo
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.theme.EcoType

@Composable
fun WelcomeScreen(
    onOpenLogin: () -> Unit,
    onOpenRegister: () -> Unit,
    onOpenPrivacy: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val colors = MaterialTheme.colorScheme
    val onGoogle = rememberGoogleSignInHandler(viewModel)

    LaunchedEffect(state.generalError) {
        state.generalError?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissGeneralError()
        }
    }
    LaunchedEffect(state.googleUnavailableMessage) {
        state.googleUnavailableMessage?.let {
            snackbar.showSnackbar(it)
            viewModel.dismissGoogleMessage()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = colors.background, contentColor = colors.onBackground) {
        Box(modifier = Modifier.safeDrawingPadding()) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                val logoSize = (maxWidth - 48.dp).coerceIn(0.dp, 272.dp)
                Column(
                    modifier = Modifier
                        .widthIn(max = 440.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .heightIn(min = maxHeight)
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterVertically),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        EcoLogo(Modifier.size(logoSize))
                        Text(
                            "Reporta. Cuida. Haz la diferencia.",
                            style = EcoType.headlineMd,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EcoPrimaryButton(
                            text = "Crear cuenta",
                            onClick = onOpenRegister,
                            enabled = !state.loading,
                            fullWidth = true,
                        )
                        GoogleButton(enabled = !state.loading, onClick = onGoogle)
                        EcoTextAction(
                            text = "Iniciar sesión",
                            onClick = onOpenLogin,
                            enabled = !state.loading,
                        )
                        EcoTextAction(text = "Política de privacidad", onClick = onOpenPrivacy)
                    }
                }
            }
            SnackbarHost(snackbar, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}
