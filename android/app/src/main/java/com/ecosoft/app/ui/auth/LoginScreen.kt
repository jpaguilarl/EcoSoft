package com.ecosoft.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.launch
import com.ecosoft.app.R
import com.ecosoft.app.BuildConfig
import com.ecosoft.app.core.designsystem.component.EcoDivider
import com.ecosoft.app.core.designsystem.component.EcoLogo
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.EcoTextField
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType

/**
 * Login (D2-T10). Brand on `display-lg-mobile`, 56 dp fields, pill CTA,
 * outlined Google button and a privacy caption. Errors are inline per field or
 * in the snackbar, never a dialog.
 */
@Composable
fun LoginScreen(
    onOpenRegister: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onRecoverPassword: () -> Unit,
    viewModel: LoginViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val keyboard = LocalSoftwareKeyboardController.current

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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = EcoSpacing.page, vertical = EcoSpacing.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(EcoSpacing.xl))
            EcoLogo(Modifier.size(128.dp))
            Spacer(Modifier.height(EcoSpacing.sm))
            Text(
                text = "Tu reporte ayuda a mantener la ciudad limpia.",
                style = EcoType.bodyMd,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(EcoSpacing.section))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EcoTextField(
                    value = state.email,
                    onValueChange = viewModel::onEmailChange,
                    label = "Correo electrónico",
                    isError = state.emailError != null,
                    errorMessage = state.emailError,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                EcoTextField(
                    value = state.password,
                    onValueChange = viewModel::onPasswordChange,
                    label = "Contraseña",
                    isError = state.passwordError != null,
                    errorMessage = state.passwordError,
                    visualTransformation = if (state.passwordVisible) {
                        androidx.compose.ui.text.input.VisualTransformation.None
                    } else {
                        androidx.compose.ui.text.input.PasswordVisualTransformation()
                    },
                    trailingIcon = if (state.passwordVisible) EcoIcons.Visibility else EcoIcons.VisibilityOff,
                    trailingIconDescription = if (state.passwordVisible) "Ocultar contraseña" else "Mostrar contraseña",
                    onTrailingIconClick = viewModel::onTogglePasswordVisibility,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = {
                            keyboard?.hide()
                            viewModel.submit()
                        },
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                EcoPrimaryButton(
                    text = "Ingresar",
                    onClick = {
                        keyboard?.hide()
                        viewModel.submit()
                    },
                    loading = state.loading,
                    fullWidth = true,
                )
                EcoTextAction("¿Olvidaste tu contraseña?", onRecoverPassword)

                EcoDivider(label = "o continúa con")
                GoogleButton(enabled = !state.loading, onClick = rememberGoogleSignInHandler(viewModel))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    EcoTextAction(
                        text = "¿No tienes cuenta? Crear cuenta",
                        onClick = onOpenRegister,
                    )
                }
            }
            Spacer(Modifier.height(EcoSpacing.section))
            Text(
                text = "Al ingresar aceptas la Política de privacidad de EcoSoft.",
                style = EcoType.caption,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            EcoTextAction(text = "Política de privacidad", onClick = onOpenPrivacy)
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )
    }
}
@Composable
internal fun GoogleButton(enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        shape = com.ecosoft.app.core.designsystem.theme.EcoShape.full,
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_google),
            contentDescription = null,
            tint = androidx.compose.ui.graphics.Color.Unspecified,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.size(12.dp))
        Text(text = "Continuar con Google", style = EcoType.labelLg)
    }
}

/**
 * Credential Manager flow (D2-T9). No `GoogleSignInClient`; failures surface as
 * a snackbar message and never block email/password access.
 */
@Composable
internal fun rememberGoogleSignInHandler(viewModel: LoginViewModel): () -> Unit {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val credentialManager = androidx.compose.runtime.remember {
        androidx.credentials.CredentialManager.create(context)
    }
    return {
        scope.launch {
            try {
                val clientId = BuildConfig.GOOGLE_WEB_CLIENT_ID.takeIf { it.isNotBlank() }
                    ?: viewModel.googleClientId()
                if (clientId.isNullOrBlank()) {
                    viewModel.onGoogleMessage("El acceso con Google aún no está habilitado para esta versión de EcoSoft.")
                    return@launch
                }
                val option = com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
                    .Builder(clientId).build()
                val request = androidx.credentials.GetCredentialRequest.Builder()
                    .addCredentialOption(option)
                    .build()
                val result = credentialManager.getCredential(context, request)
                val credential = result.credential
                if (credential is androidx.credentials.CustomCredential &&
                    credential.type == com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val idToken = com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
                        .createFrom(credential.data).idToken
                    viewModel.onGoogleIdToken(idToken)
                } else {
                    viewModel.onGoogleMessage("No se pudo obtener la cuenta de Google")
                }
            } catch (_: androidx.credentials.exceptions.GetCredentialCancellationException) {
                // The user closed the account picker.
            } catch (error: androidx.credentials.exceptions.GetCredentialException) {
                if (error is androidx.credentials.exceptions.NoCredentialException) {
                    viewModel.onGoogleMessage("No hay cuentas de Google disponibles en este dispositivo")
                } else {
                    viewModel.onGoogleMessage("Google no pudo abrir el selector de cuentas. Comprueba el acceso de Google en el dispositivo.")
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: com.ecosoft.app.core.network.DomainError) {
                viewModel.onGoogleMessage("No pudimos consultar la configuración de Google en EcoSoft. Puedes entrar con tu correo.")
            } catch (error: Exception) {
                viewModel.onGoogleMessage("Google Sign-In no está disponible en este dispositivo")
            }
        }
    }
}
