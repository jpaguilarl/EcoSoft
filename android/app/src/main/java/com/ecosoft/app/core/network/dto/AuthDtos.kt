package com.ecosoft.app.core.network.dto

import kotlinx.serialization.Serializable

@Serializable
data class RegisterRequest(
    val email: String,
    val password: String,
    val displayName: String,
    val acceptedPrivacy: Boolean,
    val firstName: String? = null,
    val lastName: String? = null,
    val birthDate: String? = null,
    val acceptedTerms: Boolean? = null,
)

@Serializable
data class LoginRequest(
    val email: String,
    val password: String,
)

@Serializable
data class GoogleAuthRequest(
    val idToken: String,
)

@Serializable
data class RefreshRequest(
    val refreshToken: String,
)

@Serializable
data class LogoutRequest(
    val refreshToken: String? = null,
)

@Serializable
data class MeUpdateRequest(
    val displayName: String,
)

@Serializable
data class UserDto(
    val id: String,
    val email: String,
    val displayName: String,
    val role: String,
    val createdAt: String? = null,
)

@Serializable
data class AuthSessionDto(
    val accessToken: String,
    val refreshToken: String,
    val expiresIn: Long,
    val user: UserDto,
)

/** RFC 9457 problem body subset used for error mapping. */
@Serializable
data class ProblemDto(
    val code: String? = null,
    val detail: String? = null,
    val title: String? = null,
    val status: Int? = null,
)

/** Maps the wire user to the domain model (role values are lowercase). */
fun UserDto.toDomain(): com.ecosoft.app.domain.model.User =
    com.ecosoft.app.domain.model.User(
        id = id,
        email = email,
        displayName = displayName,
        role = com.ecosoft.app.domain.model.UserRole.fromWire(role),
    )
