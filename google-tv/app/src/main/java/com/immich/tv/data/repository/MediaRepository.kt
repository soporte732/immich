package com.immich.tv.data.repository

import com.immich.tv.data.remote.ImmichClientFactory
import com.immich.tv.data.remote.dto.AssetDto
import com.immich.tv.data.remote.dto.SearchMetadataRequest
import com.immich.tv.domain.model.AccountProfile
import com.immich.tv.domain.model.AlbumItem
import com.immich.tv.domain.model.MediaAsset
import com.immich.tv.domain.model.MediaType

data class MediaPage(
    val items: List<MediaAsset>,
    val nextPage: Int?
)

class MediaRepository(
    private val clientFactory: ImmichClientFactory
) {

    suspend fun getMediaPage(
        account: AccountProfile,
        filterType: MediaType? = null,
        page: Int = 1,
        pageSize: Int = 80
    ): Result<MediaPage> = runCatching {
        val api = clientFactory.createApi(account.normalizedBaseUrl, account)
        val typeParam = when (filterType) {
            MediaType.IMAGE -> "IMAGE"
            MediaType.VIDEO -> "VIDEO"
            else -> null
        }
        val response = api.searchMetadata(
            SearchMetadataRequest(
                type = typeParam,
                page = page,
                size = pageSize,
                order = "desc"
            )
        )
        val mapped = response.assets.items.map { it.toDomain(account.normalizedBaseUrl) }
        val next = response.assets.nextPage?.toIntOrNull()
        MediaPage(items = mapped, nextPage = next)
    }

    suspend fun getAlbums(account: AccountProfile): Result<List<AlbumItem>> = runCatching {
        val api = clientFactory.createApi(account.normalizedBaseUrl, account)
        api.getAlbums().map { dto ->
            AlbumItem(
                id = dto.id,
                name = dto.albumName.ifBlank { "Sin título" },
                assetCount = dto.assetCount,
                thumbnailUrl = dto.albumThumbnailAssetId?.let { thumbId ->
                    "${account.normalizedBaseUrl}/api/assets/$thumbId/thumbnail?size=thumbnail"
                }
            )
        }
    }

    suspend fun getAlbumAssetsPage(
        account: AccountProfile,
        albumId: String,
        page: Int = 1,
        pageSize: Int = 100
    ): Result<MediaPage> = runCatching {
        val api = clientFactory.createApi(account.normalizedBaseUrl, account)
        val response = api.searchMetadata(
            SearchMetadataRequest(
                albumIds = listOf(albumId),
                page = page,
                size = pageSize,
                order = "desc"
            )
        )
        val mapped = response.assets.items.map { it.toDomain(account.normalizedBaseUrl) }
        val next = response.assets.nextPage?.toIntOrNull()
        if (mapped.isNotEmpty() || page > 1) {
            MediaPage(items = mapped, nextPage = next)
        } else {
            // Fallback for older Immich servers that return assets inline on GET /api/albums/{id}
            val legacy = runCatching { api.getAlbumDetail(albumId).assets }.getOrDefault(emptyList())
            MediaPage(items = legacy.map { it.toDomain(account.normalizedBaseUrl) }, nextPage = null)
        }
    }

    private fun AssetDto.toDomain(baseUrl: String): MediaAsset {
        val mediaType = when (type.uppercase()) {
            "IMAGE" -> MediaType.IMAGE
            "VIDEO" -> MediaType.VIDEO
            else -> MediaType.OTHER
        }
        return MediaAsset(
            id = id,
            type = mediaType,
            fileName = originalFileName.ifBlank { id },
            createdAt = localDateTime.ifBlank { fileCreatedAt },
            duration = duration?.takeIf { it != "0:00:00.00000" && it.isNotBlank() },
            isFavorite = isFavorite,
            thumbnailUrl = "$baseUrl/api/assets/$id/thumbnail?size=thumbnail",
            previewUrl = "$baseUrl/api/assets/$id/thumbnail?size=preview",
            videoPlaybackUrl = "$baseUrl/api/assets/$id/video/playback",
            originalUrl = "$baseUrl/api/assets/$id/original"
        )
    }
}
