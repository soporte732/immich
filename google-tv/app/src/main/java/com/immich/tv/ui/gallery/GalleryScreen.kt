package com.immich.tv.ui.gallery

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.PhotoAlbum
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SwitchAccount
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Button
import androidx.tv.material3.Card
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.immich.tv.domain.model.AccountProfile
import com.immich.tv.domain.model.AlbumItem
import com.immich.tv.domain.model.GridSizePreset
import com.immich.tv.domain.model.MediaAsset
import com.immich.tv.domain.model.MediaType
import com.immich.tv.ui.theme.ImmichColors

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun GalleryScreen(
    account: AccountProfile,
    imageLoader: ImageLoader,
    uiState: GalleryUiState,
    defaultVideoLoop: Boolean,
    defaultShuffle: Boolean,
    gridSize: GridSizePreset,
    onSelectTab: (GalleryTab) -> Unit,
    onOpenAlbum: (AlbumItem) -> Unit,
    onCloseAlbum: () -> Unit,
    onOpenAsset: (List<MediaAsset>, Int) -> Unit,
    onPlayShuffle: (List<MediaAsset>) -> Unit,
    onLoadMore: () -> Unit,
    onRefresh: () -> Unit,
    onToggleDefaultLoop: () -> Unit,
    onToggleDefaultShuffle: () -> Unit,
    onCycleGridSize: () -> Unit,
    onSwitchAccount: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(ImmichColors.Background)
    ) {
        // Barra lateral optimizada para navegación D-Pad
        Column(
            modifier = Modifier
                .width(244.dp)
                .fillMaxHeight()
                .background(ImmichColors.Surface)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color(account.accentColorHex)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = account.displayName.take(1).uppercase(),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text(
                        text = account.displayName,
                        color = ImmichColors.TextPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Immich TV",
                        color = ImmichColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            SidebarNavButton(
                title = GalleryTab.ALL.title,
                icon = Icons.Default.PhotoLibrary,
                selected = uiState.selectedTab == GalleryTab.ALL && uiState.selectedAlbum == null,
                onClick = { onSelectTab(GalleryTab.ALL) }
            )
            SidebarNavButton(
                title = GalleryTab.PHOTOS.title,
                icon = Icons.Default.Photo,
                selected = uiState.selectedTab == GalleryTab.PHOTOS && uiState.selectedAlbum == null,
                onClick = { onSelectTab(GalleryTab.PHOTOS) }
            )
            SidebarNavButton(
                title = GalleryTab.VIDEOS.title,
                icon = Icons.Default.Videocam,
                selected = uiState.selectedTab == GalleryTab.VIDEOS && uiState.selectedAlbum == null,
                onClick = { onSelectTab(GalleryTab.VIDEOS) }
            )
            SidebarNavButton(
                title = GalleryTab.ALBUMS.title,
                icon = Icons.Default.PhotoAlbum,
                selected = uiState.selectedTab == GalleryTab.ALBUMS,
                onClick = { onSelectTab(GalleryTab.ALBUMS) }
            )

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedButton(
                onClick = onCycleGridSize,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.GridView,
                    contentDescription = "Tamaño de cuadrícula",
                    tint = ImmichColors.Primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Vista: ${gridSize.label}",
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            OutlinedButton(
                onClick = onToggleDefaultShuffle,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = "Reproducción aleatoria",
                    tint = if (defaultShuffle) ImmichColors.Secondary else ImmichColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (defaultShuffle) "Aleatorio: ON" else "Aleatorio: OFF",
                    fontSize = 12.sp
                )
            }

            OutlinedButton(
                onClick = onToggleDefaultLoop,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Repeat,
                    contentDescription = "Loop automático",
                    tint = if (defaultVideoLoop) ImmichColors.Success else ImmichColors.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (defaultVideoLoop) "Loop: ON" else "Loop: OFF",
                    fontSize = 12.sp
                )
            }

            OutlinedButton(
                onClick = onRefresh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Actualizar",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Actualizar", fontSize = 13.sp)
            }

            OutlinedButton(
                onClick = onSwitchAccount,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Default.SwitchAccount,
                    contentDescription = "Cambiar cuenta",
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = "Cuentas", fontSize = 13.sp)
            }
        }

        // Contenido principal
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 22.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (uiState.selectedAlbum != null) {
                        OutlinedButton(onClick = onCloseAlbum) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Volver",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Álbumes")
                        }
                    }
                    Text(
                        text = uiState.selectedAlbum?.name ?: uiState.selectedTab.title,
                        color = ImmichColors.TextPrimary,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (uiState.assets.isNotEmpty() && !(uiState.selectedTab == GalleryTab.ALBUMS && uiState.selectedAlbum == null)) {
                    OutlinedButton(onClick = { onPlayShuffle(uiState.assets) }) {
                        Icon(
                            imageVector = Icons.Default.Shuffle,
                            contentDescription = "Reproducir aleatorio",
                            tint = ImmichColors.Secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Aleatorio", fontSize = 13.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            when {
                uiState.isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = ImmichColors.Primary)
                    }
                }
                uiState.error != null -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = uiState.error,
                                color = ImmichColors.Danger,
                                fontSize = 16.sp
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(onClick = onRefresh) {
                                Text("Reintentar")
                            }
                        }
                    }
                }
                uiState.selectedTab == GalleryTab.ALBUMS && uiState.selectedAlbum == null -> {
                    if (uiState.albums.isEmpty()) {
                        EmptyStateMessage("No se encontraron álbumes en esta cuenta.")
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(gridSize.albumColumns),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(bottom = 32.dp)
                        ) {
                            itemsIndexed(uiState.albums, key = { _, a -> a.id }) { _, album ->
                                AlbumCard(
                                    album = album,
                                    imageLoader = imageLoader,
                                    onClick = { onOpenAlbum(album) }
                                )
                            }
                        }
                    }
                }
                uiState.assets.isEmpty() -> {
                    EmptyStateMessage("No hay fotos ni videos para mostrar.")
                }
                else -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(gridSize.mediaColumns),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        contentPadding = PaddingValues(bottom = 36.dp)
                    ) {
                        itemsIndexed(uiState.assets, key = { _, asset -> asset.id }) { index, asset ->
                            if (index >= uiState.assets.size - 10) {
                                LaunchedEffect(uiState.assets.size) {
                                    onLoadMore()
                                }
                            }
                            MediaTile(
                                asset = asset,
                                imageLoader = imageLoader,
                                onClick = { onOpenAsset(uiState.assets, index) }
                            )
                        }
                        if (uiState.isLoadingMore) {
                            item(span = { GridItemSpan(gridSize.mediaColumns) }) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(
                                        color = ImmichColors.Primary,
                                        modifier = Modifier.size(28.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SidebarNavButton(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(imageVector = icon, contentDescription = title, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(text = title, fontSize = 14.sp)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(imageVector = icon, contentDescription = title, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(10.dp))
            Text(text = title, fontSize = 14.sp)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun MediaTile(
    asset: MediaAsset,
    imageLoader: ImageLoader,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 10f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ImmichColors.SurfaceElevated)
        ) {
            AsyncImage(
                model = asset.thumbnailUrl,
                imageLoader = imageLoader,
                contentDescription = asset.fileName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (asset.type == MediaType.VIDEO) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayCircle,
                        contentDescription = "Video",
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                    if (!asset.duration.isNullOrBlank()) {
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = formatDurationLabel(asset.duration),
                            color = Color.White,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AlbumCard(
    album: AlbumItem,
    imageLoader: ImageLoader,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 3f)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(ImmichColors.SurfaceElevated)
        ) {
            if (album.thumbnailUrl != null) {
                AsyncImage(
                    model = album.thumbnailUrl,
                    imageLoader = imageLoader,
                    contentDescription = album.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.7f))
                    .padding(10.dp)
            ) {
                Text(
                    text = album.name,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${album.assetCount} elementos",
                    color = ImmichColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun EmptyStateMessage(message: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = message,
            color = ImmichColors.TextSecondary,
            fontSize = 18.sp
        )
    }
}

private fun formatDurationLabel(raw: String): String {
    // Immich returns durations like "0:01:23.45000" -> "01:23"
    val clean = raw.substringBefore(".")
    val parts = clean.split(":")
    return if (parts.size == 3 && parts[0] == "0") {
        "${parts[1]}:${parts[2]}"
    } else {
        clean
    }
}
