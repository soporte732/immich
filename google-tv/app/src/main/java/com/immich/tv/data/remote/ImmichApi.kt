package com.immich.tv.data.remote

import com.immich.tv.data.remote.dto.AlbumDetailDto
import com.immich.tv.data.remote.dto.AlbumDto
import com.immich.tv.data.remote.dto.LoginRequest
import com.immich.tv.data.remote.dto.LoginResponse
import com.immich.tv.data.remote.dto.SearchMetadataRequest
import com.immich.tv.data.remote.dto.SearchMetadataResponse
import com.immich.tv.data.remote.dto.UserMeDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path

interface ImmichApi {

    @POST("api/auth/login")
    suspend fun login(@Body request: LoginRequest): LoginResponse

    @POST("api/auth/logout")
    suspend fun logout(): retrofit2.Response<Unit>

    @GET("api/users/me")
    suspend fun getMeWithApiKey(@Header("x-api-key") apiKey: String): UserMeDto

    @GET("api/users/me")
    suspend fun getMe(): UserMeDto

    @POST("api/search/metadata")
    suspend fun searchMetadata(@Body request: SearchMetadataRequest): SearchMetadataResponse

    @GET("api/albums")
    suspend fun getAlbums(): List<AlbumDto>

    @GET("api/albums/{id}")
    suspend fun getAlbumDetail(@Path("id") albumId: String): AlbumDetailDto
}
