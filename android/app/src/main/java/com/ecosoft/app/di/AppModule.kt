package com.ecosoft.app.di

import android.content.Context
import com.ecosoft.app.BuildConfig
import com.ecosoft.app.core.crypto.AndroidKeystoreKeyProvider
import com.ecosoft.app.core.crypto.KeyProvider
import com.ecosoft.app.core.network.AuthApi
import com.ecosoft.app.core.network.AuthInterceptor
import com.ecosoft.app.core.network.BaseUrlProvider
import com.ecosoft.app.core.network.TokenAuthenticator
import com.ecosoft.app.core.session.DataStoreSessionStore
import com.ecosoft.app.core.session.SessionManager
import com.ecosoft.app.core.session.SessionStore
import com.ecosoft.app.data.auth.AuthRepositoryImpl
import com.ecosoft.app.domain.repository.AuthRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideKeyProvider(): KeyProvider = AndroidKeystoreKeyProvider()

    @Provides
    @Singleton
    fun provideSessionStore(
        @ApplicationContext context: Context,
        keyProvider: KeyProvider,
    ): SessionStore = DataStoreSessionStore(context, keyProvider)

    @Provides
    @Singleton
    fun provideSessionManager(store: SessionStore): SessionManager = SessionManager(store)

    @Provides
    @Singleton
    fun provideBaseUrlProvider(): BaseUrlProvider = object : BaseUrlProvider {
        private val base = BuildConfig.BASE_URL.trimEnd('/')
        override fun refreshUrl(): String = "$base/auth/refresh"
        override fun host(): String = runCatching { URI(base).host ?: "" }.getOrDefault("")
    }

    @Provides
    @Singleton
    fun provideJson(): Json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun provideOkHttpClient(
        authInterceptor: AuthInterceptor,
        tokenAuthenticator: TokenAuthenticator,
    ): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .addInterceptor(authInterceptor)
            .authenticator(tokenAuthenticator)
        if (BuildConfig.DEBUG) {
            // Debug-only HTTP logging with headers redacted (D2-T7).
            val logging = HttpLoggingInterceptor().apply {
                level = HttpLoggingInterceptor.Level.BASIC
                redactHeader("Authorization")
                redactHeader("Cookie")
            }
            builder.addInterceptor(logging)
        }
        return builder.build()
    }

    @Provides
    @Singleton
    fun provideRetrofit(client: OkHttpClient, json: Json): Retrofit {
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl(BuildConfig.BASE_URL.trimEnd('/') + "/")
            .client(client)
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
    }

    @Provides
    @Singleton
    fun provideAuthApi(retrofit: Retrofit): AuthApi = retrofit.create(AuthApi::class.java)

    @Provides
    fun provideRewardsApi(retrofit: Retrofit): com.ecosoft.app.core.network.RewardsApi =
        retrofit.create(com.ecosoft.app.core.network.RewardsApi::class.java)

    @Provides
    @Singleton
    fun provideAuthRepository(impl: AuthRepositoryImpl): AuthRepository = impl
}
