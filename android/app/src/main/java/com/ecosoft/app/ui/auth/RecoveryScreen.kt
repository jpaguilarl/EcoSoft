package com.ecosoft.app.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.ecosoft.app.core.designsystem.component.EcoPrimaryButton
import com.ecosoft.app.core.designsystem.component.EcoTextAction
import com.ecosoft.app.core.designsystem.component.EcoTextField
import com.ecosoft.app.core.designsystem.component.EcoTopBar
import com.ecosoft.app.core.designsystem.icon.EcoIcons
import com.ecosoft.app.core.designsystem.theme.EcoSpacing
import com.ecosoft.app.core.designsystem.theme.EcoType
import com.ecosoft.app.core.network.AuthApi
import com.ecosoft.app.core.network.PasswordRequest
import com.ecosoft.app.core.network.PasswordReset
import com.ecosoft.app.data.auth.AuthRepositoryImpl
import com.ecosoft.app.domain.validation.FieldValidators
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@HiltViewModel
class RecoveryViewModel @Inject constructor(private val api: AuthApi) : ViewModel() {
    suspend fun request(email: String) = check(api.requestPassword(PasswordRequest(email)))
    suspend fun reset(email: String, code: String, password: String) =
        check(api.resetPassword(PasswordReset(email, code, password)))

    private fun check(reply: retrofit2.Response<Unit>) {
        if (reply.isSuccessful) return
        if (reply.code() == 404) error("La recuperación por correo aún no está habilitada en este servidor.")
        throw AuthRepositoryImpl.toDomainError(reply)
    }
}

@Composable
fun RecoveryScreen(onBack: () -> Unit, viewModel: RecoveryViewModel = hiltViewModel()) {
    var email by rememberSaveable { mutableStateOf("") }
    var requested by rememberSaveable { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var finished by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submit(resend: Boolean = false) {
        message = FieldValidators.validateEmail(email)
        if (message != null || busy) return
        if (requested && !resend) {
            message = if (!code.trim().matches(Regex("[a-fA-F0-9]{32}"))) "Ingresa el código completo del correo" else
                FieldValidators.validatePassword(password) ?: FieldValidators.validateConfirmation(password, confirm)
            if (message != null) return
        }
        busy = true
        scope.launch {
            try {
                if (requested && !resend) {
                    viewModel.reset(email.trim(), code.trim(), password)
                    finished = true
                    message = "Contraseña actualizada. Ya puedes iniciar sesión."
                } else {
                    viewModel.request(email.trim())
                    requested = true
                    message = "Si existe una cuenta con contraseña para ese correo, recibirás un código válido durante 20 minutos."
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: "No pudimos completar la solicitud."
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
        EcoTopBar("Recuperar contraseña", navigationIcon = EcoIcons.Back, onNavigationClick = onBack)
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(EcoSpacing.page),
            verticalArrangement = Arrangement.spacedBy(EcoSpacing.md),
        ) {
            if (!finished) {
                EcoTextField(email, { email = it; requested = false; code = ""; message = null }, "Correo de tu cuenta",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
                if (requested) {
                    EcoTextField(code, { code = it }, "Código del correo", modifier = Modifier.fillMaxWidth())
                    EcoTextField(password, { password = it }, "Nueva contraseña", visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    EcoTextField(confirm, { confirm = it }, "Confirmar contraseña", visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                }
            }
            message?.let { Text(it, style = EcoType.bodyMd) }
            EcoPrimaryButton(
                text = when { finished -> "Volver a iniciar sesión"; requested -> "Guardar contraseña"; else -> "Enviar código" },
                onClick = { if (finished) onBack() else submit() },
                loading = busy,
                fullWidth = true,
            )
            if (requested && !finished) EcoTextAction("Enviar otro código", { submit(resend = true) }, enabled = !busy)
        }
    }
}
