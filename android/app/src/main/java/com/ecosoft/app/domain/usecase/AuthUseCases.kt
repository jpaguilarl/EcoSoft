package com.ecosoft.app.domain.usecase

import com.ecosoft.app.domain.model.User
import com.ecosoft.app.domain.repository.AuthRepository
import com.ecosoft.app.domain.repository.RegistrationForm
import com.ecosoft.app.domain.validation.FieldValidators
import javax.inject.Inject

/**
 * Thin use cases keep ViewModels free of policy and make the D2 acceptance
 * flows (register → logout → login → google) explicit.
 */
open class LoginUseCase @Inject constructor(
    private val repository: AuthRepository,
) {
    /** @throws com.ecosoft.app.core.network.DomainError */
    open suspend operator fun invoke(email: String, password: String): User {
        FieldValidators.validateEmail(email)?.let { throw UseCaseValidationError(it) }
        if (password.isBlank()) throw UseCaseValidationError("Ingresa tu contraseña")
        return repository.login(email, password)
    }
}

open class RegisterUseCase @Inject constructor(
    private val repository: AuthRepository,
) {
    /** @throws com.ecosoft.app.core.network.DomainError */
    open suspend operator fun invoke(
        displayName: String,
        email: String,
        password: String,
        confirm: String,
        acceptedPrivacy: Boolean,
        form: RegistrationForm? = null,
    ): User {
        if (!acceptedPrivacy) throw UseCaseValidationError("Debes aceptar la política de privacidad")
        FieldValidators.validateDisplayName(displayName)?.let { throw UseCaseValidationError(it) }
        FieldValidators.validateEmail(email)?.let { throw UseCaseValidationError(it) }
        FieldValidators.validatePassword(password)?.let { throw UseCaseValidationError(it) }
        FieldValidators.validateConfirmation(password, confirm)
            ?.let { throw UseCaseValidationError(it) }
        if (form == null) return repository.register(email, password, displayName)
        if (!form.acceptedTerms) throw UseCaseValidationError("Acepta las normas de convivencia")
        FieldValidators.validateName(form.firstName, "tu nombre")?.let { throw UseCaseValidationError(it) }
        FieldValidators.validateName(form.lastName, "tus apellidos")?.let { throw UseCaseValidationError(it) }
        FieldValidators.validateBirthDate(form.birthDate)?.let { throw UseCaseValidationError(it) }
        return repository.register(email, password, displayName, form)
    }
}

open class GoogleSignInUseCase @Inject constructor(
    private val repository: AuthRepository,
) {
    suspend fun clientId(): String? = repository.googleClientId()
    /** @throws com.ecosoft.app.core.network.DomainError */
    open suspend operator fun invoke(idToken: String): User {
        if (idToken.isBlank()) throw UseCaseValidationError("No se pudo obtener la cuenta de Google")
        return repository.loginWithGoogle(idToken)
    }
}

class LogoutUseCase @Inject constructor(
    private val repository: AuthRepository,
) {
    suspend operator fun invoke() = repository.logout()
}

/** A local validation failed before reaching the API. */
class UseCaseValidationError(override val message: String) :
    IllegalStateException(message)
