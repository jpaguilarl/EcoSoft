package com.ecosoft.app.data.auth

import com.ecosoft.app.core.network.AuthApi
import com.ecosoft.app.core.network.DomainError
import com.ecosoft.app.core.network.dto.AuthSessionDto
import com.ecosoft.app.core.network.dto.GoogleAuthRequest
import com.ecosoft.app.core.network.dto.LoginRequest
import com.ecosoft.app.core.network.dto.LogoutRequest
import com.ecosoft.app.core.network.dto.MeUpdateRequest
import com.ecosoft.app.core.network.dto.ProblemDto
import com.ecosoft.app.core.network.dto.RegisterRequest
import com.ecosoft.app.core.network.dto.UserDto
import com.ecosoft.app.core.network.dto.toDomain
import com.ecosoft.app.core.session.SessionManager
import com.ecosoft.app.domain.model.User
import com.ecosoft.app.domain.repository.AuthRepository
import com.ecosoft.app.domain.repository.RegistrationForm
import java.io.IOException
import java.util.concurrent.TimeoutException
import kotlinx.serialization.json.Json
import retrofit2.HttpException
import retrofit2.Response
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    private val api: AuthApi,
    private val sessionManager: SessionManager,
) : AuthRepository {

    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun register(email: String, password: String, displayName: String): User =
        withErrorMapping {
            val response = api.register(
                RegisterRequest(email.trim(), password, displayName.trim(), acceptedPrivacy = true),
            )
            handleSessionResponse(response)
        }

    override suspend fun login(email: String, password: String): User = withErrorMapping {
        val response = api.login(LoginRequest(email.trim(), password))
        handleSessionResponse(response)
    }

    override suspend fun register(email: String, password: String, displayName: String, form: RegistrationForm): User =
        withErrorMapping {
            handleSessionResponse(api.register(RegisterRequest(
                email.trim(), password, displayName.trim(), acceptedPrivacy = true,
                firstName = form.firstName.trim(), lastName = form.lastName.trim(),
                birthDate = form.birthDate.toString(), acceptedTerms = form.acceptedTerms,
            )))
        }

    override suspend fun loginWithGoogle(idToken: String): User = withErrorMapping {
        val response = api.google(GoogleAuthRequest(idToken))
        handleSessionResponse(response)
    }

    override suspend fun googleClientId(): String? = withErrorMapping {
        val response = api.providers()
        if (response.code() == 404) null else requireBody(response).googleWebClientId
    }

    override suspend fun logout() {
        // Best effort per D2: the local session always dies, even if the API
        // is unreachable; the server family also expires on its own.
        runCatching { api.logout(LogoutRequest(refreshToken = null)) }
        sessionManager.logout()
    }

    override suspend fun me(): User = withErrorMapping {
        val response = api.me()
        val user = requireBody(response).toDomain()
        sessionManager.cacheProfile(user)
        user
    }

    override suspend fun updateDisplayName(displayName: String): User = withErrorMapping {
        val response = api.updateMe(MeUpdateRequest(displayName.trim()))
        val user = requireBody(response).toDomain()
        sessionManager.cacheProfile(user)
        user
    }
    override suspend fun deleteAccount() = withErrorMapping {
        val response = api.deleteMe()
        if (!response.isSuccessful) throw toDomainError(response)
        sessionManager.logout()
    }

    private suspend fun handleSessionResponse(response: Response<AuthSessionDto>): User {
        val session = requireBody(response)
        sessionManager.onSessionPayload(
            accessToken = session.accessToken,
            refreshToken = session.refreshToken,
            user = session.user.toDomain(),
            profileJson = json.encodeToString(UserDto.serializer(), session.user),
        )
        return session.user.toDomain()
    }

    private fun <T : Any> requireBody(response: Response<T>): T {
        if (!response.isSuccessful) throw toDomainError(response)
        return response.body() ?: throw DomainError.Server(response.code(), "Respuesta vacía del servidor")
    }

    private suspend fun <T> withErrorMapping(block: suspend () -> T): T =
        runCatching { block() }.getOrElse { throw mapThrowable(it) }

    companion object {
        fun toDomainError(response: Response<*>): DomainError {
            val problem = runCatching {
                json.decodeFromString(ProblemDto.serializer(), response.errorBody()?.string().orEmpty())
            }.getOrNull()
            val code = problem?.code ?: "HTTP_${response.code()}"
            return DomainError.Api(code, problem?.detail ?: problem?.title)
        }

        fun mapThrowable(throwable: Throwable): DomainError = when (throwable) {
            is DomainError -> throwable
            is HttpException -> throwable.response()?.let(::toDomainError) ?: DomainError.Server(500, null)
            is IOException -> DomainError.Network
            is TimeoutException -> DomainError.Timeout
            else -> DomainError.Unexpected(throwable)
        }

        private val json = Json { ignoreUnknownKeys = true }
    }
}
