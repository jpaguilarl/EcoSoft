package com.ecosoft.app.ui.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.domain.repository.RegistrationForm
import java.time.LocalDate
import com.ecosoft.app.domain.usecase.RegisterUseCase
import com.ecosoft.app.domain.usecase.UseCaseValidationError
import com.ecosoft.app.domain.validation.FieldValidators
import com.ecosoft.app.domain.validation.PasswordChecks
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class RegisterUiState(
    val displayName: String = "",
    val lastName: String = "",
    val birthDate: LocalDate? = null,
    val email: String = "",
    val password: String = "",
    val confirm: String = "",
    val passwordVisible: Boolean = false,
    val acceptedPrivacy: Boolean = false,
    val acceptedTerms: Boolean = false,
    val loading: Boolean = false,
    val displayNameError: String? = null,
    val lastNameError: String? = null,
    val birthDateError: String? = null,
    val emailError: String? = null,
    val passwordError: String? = null,
    val confirmError: String? = null,
    val generalError: String? = null,
) {
    val checklist: PasswordChecks
        get() = FieldValidators.passwordChecklist(password)
    val canSubmit: Boolean
        get() = !loading && acceptedPrivacy && acceptedTerms &&
            FieldValidators.validateName(displayName, "tu nombre") == null &&
            FieldValidators.validateName(lastName, "tus apellidos") == null &&
            FieldValidators.validateDisplayName("${displayName.trim()} ${lastName.trim()}") == null &&
            FieldValidators.validateBirthDate(birthDate) == null && FieldValidators.validateEmail(email) == null &&
            checklist.allMet && password == confirm
}

@HiltViewModel
class RegisterViewModel @Inject constructor(
    private val register: RegisterUseCase,
) : ViewModel() {

    private val _uiState = MutableStateFlow(RegisterUiState())
    val uiState: StateFlow<RegisterUiState> = _uiState.asStateFlow()

    fun onDisplayNameChange(value: String) =
        update { copy(displayName = value, displayNameError = null, generalError = null) }

    fun onLastNameChange(value: String) =
        update { copy(lastName = value, lastNameError = null, displayNameError = null, generalError = null) }

    fun onEmailChange(value: String) =
        update { copy(email = value, emailError = null, generalError = null) }

    fun onBirthDateChange(value: LocalDate) =
        update { copy(birthDate = value, birthDateError = FieldValidators.validateBirthDate(value), generalError = null) }

    fun onAcceptTerms(accepted: Boolean) = update { copy(acceptedTerms = accepted) }

    fun onPasswordChange(value: String) = update {
        copy(
            password = value,
            passwordError = null,
            confirmError = if (confirm.isNotEmpty() && confirm != value) {
                "Las contraseñas no coinciden"
            } else {
                null
            },
            generalError = null,
        )
    }

    fun onConfirmChange(value: String) = update {
        copy(
            confirm = value,
            confirmError = if (value.isNotEmpty() && value != password) {
                "Las contraseñas no coinciden"
            } else {
                null
            },
        )
    }

    fun onTogglePasswordVisibility() = update { copy(passwordVisible = !passwordVisible) }

    fun onAcceptPrivacy(accepted: Boolean) = update { copy(acceptedPrivacy = accepted) }

    fun dismissGeneralError() = update { copy(generalError = null) }

    fun submit() {
        val current = _uiState.value
        if (current.loading) return
        val fullName = "${current.displayName.trim()} ${current.lastName.trim()}"
        val nameError = FieldValidators.validateName(current.displayName, "tu nombre")
            ?: FieldValidators.validateDisplayName(fullName)
        val lastNameError = FieldValidators.validateName(current.lastName, "tus apellidos")
        val birthDateError = FieldValidators.validateBirthDate(current.birthDate)
        val emailError = FieldValidators.validateEmail(current.email)
        val passwordError = FieldValidators.validatePassword(current.password)
        val confirmError = FieldValidators.validateConfirmation(current.password, current.confirm)
        if (!current.canSubmit) {
            update {
                copy(
                    displayNameError = nameError,
                    lastNameError = lastNameError,
                    birthDateError = birthDateError,
                    emailError = emailError,
                    passwordError = passwordError,
                    confirmError = confirmError,
                    generalError = if (!current.acceptedTerms || !current.acceptedPrivacy) "Acepta las normas y el aviso de privacidad" else null,
                )
            }
            return
        }
        _uiState.value = current.copy(loading = true, generalError = null)
        viewModelScope.launch {
            val failure = runCatching {
                register(
                    displayName = fullName,
                    email = current.email,
                    password = current.password,
                    confirm = current.confirm,
                    acceptedPrivacy = current.acceptedPrivacy,
                    form = RegistrationForm(current.displayName, current.lastName, requireNotNull(current.birthDate), current.acceptedTerms),
                )
            }.exceptionOrNull()
            _uiState.value = _uiState.value.copy(
                loading = false,
                generalError = failure?.let(::friendlyMessage),
            )
        }
    }

    private fun update(reducer: RegisterUiState.() -> RegisterUiState) {
        _uiState.value = _uiState.value.reducer()
    }

    private fun friendlyMessage(error: Throwable): String = when (error) {
        is UseCaseValidationError -> error.message
        is DomainError.Api -> when {
            error.isEmailTaken -> "Ya existe una cuenta con este correo."
            else -> error.message ?: "No pudimos crear tu cuenta. Inténtalo de nuevo."
        }
        DomainError.Network -> "Sin conexión. Revisa tu internet e inténtalo de nuevo."
        DomainError.Timeout -> "La conexión tardó demasiado. Inténtalo de nuevo."
        is DomainError.Server -> "El servicio no está disponible en este momento."
        is DomainError.Unexpected -> "Algo salió mal. Inténtalo de nuevo."
        else -> "Algo salió mal. Inténtalo de nuevo."
    }
}
