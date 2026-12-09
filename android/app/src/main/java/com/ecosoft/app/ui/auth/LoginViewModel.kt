package com.ecosoft.app.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.domain.usecase.GoogleSignInUseCase
import com.ecosoft.app.domain.usecase.LoginUseCase
import com.ecosoft.app.domain.usecase.UseCaseValidationError
import com.ecosoft.app.domain.validation.FieldValidators
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LoginUiState(
    val email: String = "",
    val password: String = "",
    val passwordVisible: Boolean = false,
    val loading: Boolean = false,
    val emailError: String? = null,
    val passwordError: String? = null,
    val generalError: String? = null,
    val googleUnavailableMessage: String? = null,
) {
    val canSubmit: Boolean
        get() = !loading && email.isNotBlank() && password.isNotBlank() &&
            emailError == null && passwordError == null
}

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val login: LoginUseCase,
    private val googleSignIn: GoogleSignInUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(LoginUiState())
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    fun onEmailChange(value: String) = update { copy(email = value, emailError = null, generalError = null) }

    fun onPasswordChange(value: String) = update {
        copy(password = value, passwordError = null, generalError = null)
    }

    fun onTogglePasswordVisibility() = update { copy(passwordVisible = !passwordVisible) }

    fun onGoogleMessage(message: String) = update { copy(googleUnavailableMessage = message) }

    suspend fun googleClientId(): String? = googleSignIn.clientId()

    fun dismissGoogleMessage() = update { copy(googleUnavailableMessage = null) }

    fun dismissGeneralError() = update { copy(generalError = null) }

    fun submit() {
        val current = _uiState.value
        if (current.loading) return // double-submit guard (D2-T8)
        val emailError = FieldValidators.validateEmail(current.email)
        val passwordError = FieldValidators.validatePassword(current.password)
        if (emailError != null || passwordError != null) {
            update { copy(emailError = emailError, passwordError = passwordError) }
            return
        }
        _uiState.value = current.copy(loading = true, generalError = null)
        viewModelScope.launch {
            val failure = runCatching { login(current.email, current.password) }
                .exceptionOrNull()
            _uiState.value = _uiState.value.copy(
                loading = false,
                generalError = failure?.let(::friendlyMessage),
            )
        }
    }

    fun onGoogleIdToken(idToken: String) {
        if (_uiState.value.loading) return
        update { copy(loading = true, generalError = null) }
        viewModelScope.launch {
            val failure = runCatching { googleSignIn(idToken) }.exceptionOrNull()
            _uiState.value = _uiState.value.copy(
                loading = false,
                generalError = failure?.let(::friendlyMessage),
            )
        }
    }

    private fun update(reducer: LoginUiState.() -> LoginUiState) {
        _uiState.value = _uiState.value.reducer()
    }

    private fun friendlyMessage(error: Throwable): String = when (error) {
        is UseCaseValidationError -> error.message
        is DomainError.Api -> when {
            error.isInvalidCredentials -> "El correo o la contraseña no son correctos."
            error.isAccountLinkRequired ->
                "Ya existe una cuenta con este correo. Inicia sesión con tu contraseña."
            error.isSessionExpired -> "Tu sesión expiró. Vuelve a ingresar."
            else -> error.message ?: "No pudimos completar la operación. Inténtalo de nuevo."
        }
        DomainError.Network -> "Sin conexión. Revisa tu internet e inténtalo de nuevo."
        DomainError.Timeout -> "La conexión tardó demasiado. Inténtalo de nuevo."
        is DomainError.Server -> "El servicio no está disponible en este momento."
        is DomainError.Unexpected -> "Algo salió mal. Inténtalo de nuevo."
        else -> "Algo salió mal. Inténtalo de nuevo."
    }
}
