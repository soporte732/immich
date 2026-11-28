package com.immich.tv.data.remote.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class LoginRequest(
    val email: String,
    val password: String
)

@Serializable
data class LoginResponse(
    val accessToken: String,
    val userId: String,
    val userEmail: String = "",
    val name: String = ""
)

@Serializable
data class UserMeDto(
    val id: String,
    val email: String = "",
    val name: String = ""
)

@Serializable
data class SearchMetadataRequest(
    val type: String? = null,
    val albumIds: List<String>? = null,
    val page: Int = 1,
    val size: Int = 100,
    val order: String = "desc",
    val withExif: Boolean = false
)

@Serializable
data class SearchMetadataResponse(
    val assets: SearchAssetPageDto = SearchAssetPageDto()
)

@Serializable
data class SearchAssetPageDto(
    val items: List<AssetDto> = emptyList(),
    val nextPage: String? = null
)

@Serializable
data class AssetDto(
    val id: String,
    val type: String = "IMAGE",
    val originalFileName: String = "",
    val fileCreatedAt: String = "",
    val localDateTime: String = "",
    val duration: String? = null,
    val isFavorite: Boolean = false
)

@Serializable
data class AlbumDto(
    val id: String,
    val albumName: String = "",
    val assetCount: Int = 0,
    val albumThumbnailAssetId: String? = null
)

@Serializable
data class AlbumDetailDto(
    val id: String,
    val albumName: String = "",
    val assets: List<AssetDto> = emptyList()
)
