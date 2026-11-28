package com.immich.tv.ui.gallery

import com.immich.tv.data.repository.MediaRepository
import com.immich.tv.domain.model.AccountProfile
import com.immich.tv.domain.model.AlbumItem
import com.immich.tv.domain.model.MediaAsset
import com.immich.tv.domain.model.MediaType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class GalleryTab(val title: String) {
    ALL("Todo"),
    PHOTOS("Fotos"),
    VIDEOS("Videos"),
    ALBUMS("Álbumes")
}

data class GalleryUiState(
    val selectedTab: GalleryTab = GalleryTab.ALL,
    val selectedAlbum: AlbumItem? = null,
    val assets: List<MediaAsset> = emptyList(),
    val albums: List<AlbumItem> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val nextPage: Int? = null,
    val error: String? = null
)

class GalleryController(
    private val mediaRepository: MediaRepository,
    private val scope: CoroutineScope
) {
    private val _state = MutableStateFlow(GalleryUiState())
    val state: StateFlow<GalleryUiState> = _state.asStateFlow()

    private var currentAccount: AccountProfile? = null

    fun bindAccount(account: AccountProfile) {
        if (currentAccount?.id != account.id) {
            currentAccount = account
            _state.value = GalleryUiState(selectedTab = GalleryTab.ALL)
            loadCurrentTab()
        }
    }

    fun selectTab(tab: GalleryTab) {
        _state.update {
            it.copy(
                selectedTab = tab,
                selectedAlbum = null,
                assets = emptyList(),
                nextPage = null,
                error = null
            )
        }
        loadCurrentTab()
    }

    fun openAlbum(album: AlbumItem) {
        val account = currentAccount ?: return
        _state.update { it.copy(selectedAlbum = album, isLoading = true, error = null, assets = emptyList(), nextPage = null) }
        scope.launch {
            mediaRepository.getAlbumAssetsPage(account, album.id, page = 1)
                .onSuccess { page ->
                    _state.update { it.copy(assets = page.items, nextPage = page.nextPage, isLoading = false) }
                }
                .onFailure { err ->
                    _state.update { it.copy(isLoading = false, error = err.localizedMessage ?: "Error al cargar álbum") }
                }
        }
    }

    fun closeAlbum() {
        _state.update { it.copy(selectedAlbum = null, assets = emptyList(), error = null) }
    }

    fun refresh() {
        val album = _state.value.selectedAlbum
        if (album != null) {
            openAlbum(album)
        } else {
            loadCurrentTab()
        }
    }

    fun loadMoreIfAvailable() {
        val account = currentAccount ?: return
        val current = _state.value
        val next = current.nextPage ?: return
        if (current.isLoading || current.isLoadingMore) return
        if (current.selectedTab == GalleryTab.ALBUMS && current.selectedAlbum == null) return

        _state.update { it.copy(isLoadingMore = true) }
        scope.launch {
            val album = current.selectedAlbum
            val result = if (album != null) {
                mediaRepository.getAlbumAssetsPage(account, album.id, page = next)
            } else {
                val filter = when (current.selectedTab) {
                    GalleryTab.PHOTOS -> MediaType.IMAGE
                    GalleryTab.VIDEOS -> MediaType.VIDEO
                    else -> null
                }
                mediaRepository.getMediaPage(account, filterType = filter, page = next)
            }
            result
                .onSuccess { page ->
                    _state.update {
                        it.copy(
                            assets = it.assets + page.items,
                            nextPage = page.nextPage,
                            isLoadingMore = false
                        )
                    }
                }
                .onFailure {
                    _state.update { it.copy(isLoadingMore = false) }
                }
        }
    }

    private fun loadCurrentTab() {
        val account = currentAccount ?: return
        val tab = _state.value.selectedTab
        _state.update { it.copy(isLoading = true, error = null) }

        scope.launch {
            if (tab == GalleryTab.ALBUMS) {
                mediaRepository.getAlbums(account)
                    .onSuccess { list ->
                        _state.update { it.copy(albums = list, isLoading = false) }
                    }
                    .onFailure { err ->
                        _state.update { it.copy(isLoading = false, error = err.localizedMessage ?: "Error al cargar álbumes") }
                    }
            } else {
                val filter = when (tab) {
                    GalleryTab.PHOTOS -> MediaType.IMAGE
                    GalleryTab.VIDEOS -> MediaType.VIDEO
                    else -> null
                }
                mediaRepository.getMediaPage(account, filterType = filter, page = 1)
                    .onSuccess { page ->
                        _state.update {
                            it.copy(
                                assets = page.items,
                                nextPage = page.nextPage,
                                isLoading = false
                            )
                        }
                    }
                    .onFailure { err ->
                        _state.update { it.copy(isLoading = false, error = err.localizedMessage ?: "Error al cargar galería") }
                    }
            }
        }
    }
}
