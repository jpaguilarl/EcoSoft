package com.ecosoft.app.core.network

import com.ecosoft.app.core.network.dto.AuthSessionDto
import com.ecosoft.app.core.network.dto.GoogleAuthRequest
import com.ecosoft.app.core.network.dto.LoginRequest
import com.ecosoft.app.core.network.dto.LogoutRequest
import com.ecosoft.app.core.network.dto.MeUpdateRequest
import com.ecosoft.app.core.network.dto.RefreshRequest
import com.ecosoft.app.core.network.dto.RegisterRequest
import com.ecosoft.app.core.network.dto.UserDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.PATCH
import retrofit2.http.POST

/** EcoSoft `/v1` auth + profile endpoints (contract frozen in D2). */
interface AuthApi {
    @Headers("X-EcoSkip-Auth: 1")
    @POST("auth/register")
    suspend fun register(@Body body: RegisterRequest): Response<AuthSessionDto>

    @Headers("X-EcoSkip-Auth: 1")
    @POST("auth/login")
    suspend fun login(@Body body: LoginRequest): Response<AuthSessionDto>

    @Headers("X-EcoSkip-Auth: 1")
    @POST("auth/google")
    suspend fun google(@Body body: GoogleAuthRequest): Response<AuthSessionDto>

    @Headers("X-EcoSkip-Auth: 1")
    @GET("auth/providers")
    suspend fun providers(): Response<AuthProvidersDto>

    @Headers("X-EcoSkip-Auth: 1")
    @POST("auth/password/request")
    suspend fun requestPassword(@Body body: PasswordRequest): Response<Unit>

    @Headers("X-EcoSkip-Auth: 1")
    @POST("auth/password/reset")
    suspend fun resetPassword(@Body body: PasswordReset): Response<Unit>

    @Headers("X-EcoSkip-Auth: 1")
    @POST("auth/refresh")
    suspend fun refresh(@Body body: RefreshRequest): Response<AuthSessionDto>

    @POST("auth/logout")
    suspend fun logout(@Body body: LogoutRequest): Response<Unit>

    @GET("me")
    suspend fun me(): Response<UserDto>

    @PATCH("me")
    suspend fun updateMe(@Body body: MeUpdateRequest): Response<UserDto>

    @DELETE("me")
    suspend fun deleteMe(): Response<Unit>
}

@kotlinx.serialization.Serializable
data class AuthProvidersDto(val googleWebClientId: String? = null)

@kotlinx.serialization.Serializable
data class PasswordRequest(val email: String)

@kotlinx.serialization.Serializable
data class PasswordReset(val email: String, val code: String, val password: String)
