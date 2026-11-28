package com.immich.tv.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class AuthType {
    ACCESS_TOKEN,
    API_KEY
}

@Serializable
data class AccountProfile(
    val id: String,
    val displayName: String,
    val email: String,
    val serverUrl: String,
    val authType: AuthType,
    val credential: String,
    val accentColorHex: Long = 0xFF4250AF,
    val pinHash: String? = null,
    val pinSalt: String? = null,
    val isHidden: Boolean = false
) {
    val normalizedBaseUrl: String
        get() = serverUrl.trim().trimEnd('/')

    val hasPin: Boolean
        get() = !pinHash.isNullOrBlank() && !pinSalt.isNullOrBlank()
}

enum class MediaType {
    IMAGE,
    VIDEO,
    OTHER
}

data class MediaAsset(
    val id: String,
    val type: MediaType,
    val fileName: String,
    val createdAt: String,
    val duration: String?,
    val isFavorite: Boolean,
    val thumbnailUrl: String,
    val previewUrl: String,
    val videoPlaybackUrl: String,
    val originalUrl: String
)

data class AlbumItem(
    val id: String,
    val name: String,
    val assetCount: Int,
    val thumbnailUrl: String?
)
