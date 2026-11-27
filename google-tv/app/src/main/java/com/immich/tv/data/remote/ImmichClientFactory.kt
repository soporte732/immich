package com.immich.tv.data.remote

import com.immich.tv.domain.model.AccountProfile
import com.immich.tv.domain.model.AuthType
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit

class ImmichClientFactory {

    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
    }

    fun createOkHttpClient(account: AccountProfile?): OkHttpClient {
        val authInterceptor = Interceptor { chain ->
            val original = chain.request()
            val builder = original.newBuilder()
                .header("Accept", "application/json")

            if (account != null) {
                when (account.authType) {
                    AuthType.ACCESS_TOKEN -> builder.header("Authorization", "Bearer ${account.credential}")
                    AuthType.API_KEY -> builder.header("x-api-key", account.credential)
                }
            }
            chain.proceed(builder.build())
        }

        val logging = HttpLoggingInterceptor().apply {
            level = HttpLoggingInterceptor.Level.BASIC
        }

        return OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .addInterceptor(logging)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    fun createApi(baseUrl: String, account: AccountProfile? = null): ImmichApi {
        val sanitizedUrl = baseUrl.trim().trimEnd('/') + "/"
        val contentType = "application/json".toMediaType()
        return Retrofit.Builder()
            .baseUrl(sanitizedUrl)
            .client(createOkHttpClient(account))
            .addConverterFactory(json.asConverterFactory(contentType))
            .build()
            .create(ImmichApi::class.java)
    }
}
