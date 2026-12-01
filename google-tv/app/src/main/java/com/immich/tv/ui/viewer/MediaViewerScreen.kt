package com.immich.tv.ui.viewer

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.immich.tv.domain.model.MediaAsset
import com.immich.tv.domain.model.MediaType
import com.immich.tv.ui.theme.ImmichColors
import com.immich.tv.ui.theme.ImmichTvTheme
import kotlinx.coroutines.delay
import kotlin.random.Random

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun MediaViewerScreen(
    assets: List<MediaAsset>,
    initialIndex: Int,
    defaultVideoLoop: Boolean,
    defaultShuffle: Boolean,
    imageLoader: ImageLoader,
    videoDataSourceFactory: OkHttpDataSource.Factory,
    onClose: () -> Unit
) {
    if (assets.isEmpty()) {
        onClose()
        return
    }

    var currentIndex by remember { mutableIntStateOf(initialIndex.coerceIn(0, assets.lastIndex)) }
    var isShuffleEnabled by remember { mutableStateOf(defaultShuffle) }
    var isLoopEnabled by remember { mutableStateOf(if (defaultShuffle) false else defaultVideoLoop) }
    var showControls by remember { mutableStateOf(!defaultShuffle) }
    val shuffleHistory = remember { mutableStateListOf<Int>() }

    val currentAsset = assets[currentIndex]

    val hasPrevious = if (isShuffleEnabled) shuffleHistory.isNotEmpty() else currentIndex > 0
    val hasNext = if (isShuffleEnabled) assets.size > 1 else currentIndex < assets.lastIndex

    fun goNext() {
        if (isShuffleEnabled && assets.size > 1) {
            var nextIdx = Random.nextInt(assets.size)
            if (nextIdx == currentIndex) {
                nextIdx = (currentIndex + 1 + Random.nextInt(assets.size - 1)) % assets.size
            }
            if (shuffleHistory.size >= 50) {
                shuffleHistory.removeAt(0)
            }
            shuffleHistory.add(currentIndex)
            showControls = false
            currentIndex = nextIdx
        } else if (currentIndex < assets.lastIndex) {
            currentIndex++
        }
    }

    fun goPrevious() {
        if (isShuffleEnabled && shuffleHistory.isNotEmpty()) {
            showControls = false
            currentIndex = shuffleHistory.removeAt(shuffleHistory.lastIndex)
        } else if (currentIndex > 0) {
            currentIndex--
        }
    }

    BackHandler {
        if (showControls) {
            showControls = false
        } else {
            onClose()
        }
    }

    // El reproductor siempre usa tema oscuro cinematográfico para máximo contraste sobre video/foto
    ImmichTvTheme(lightMode = false) {
        if (currentAsset.type == MediaType.VIDEO) {
            VideoPlayerView(
                asset = currentAsset,
                indexLabel = "${currentIndex + 1} / ${assets.size}",
                isLoopEnabled = isLoopEnabled,
                isShuffleEnabled = isShuffleEnabled,
                showControls = showControls,
                onShowControlsChange = { showControls = it },
                onToggleLoop = {
                    val next = !isLoopEnabled
                    isLoopEnabled = next
                    if (next) isShuffleEnabled = false
                },
                onToggleShuffle = {
                    val next = !isShuffleEnabled
                    isShuffleEnabled = next
                    if (next) isLoopEnabled = false
                },
                dataSourceFactory = videoDataSourceFactory,
                hasPrevious = hasPrevious,
                hasNext = hasNext,
                onPrevious = ::goPrevious,
                onNext = ::goNext,
                onClose = onClose
            )
        } else {
            PhotoViewerView(
                asset = currentAsset,
                indexLabel = "${currentIndex + 1} / ${assets.size}",
                isShuffleEnabled = isShuffleEnabled,
                showOverlay = showControls,
                onShowOverlayChange = { showControls = it },
                imageLoader = imageLoader,
                hasPrevious = hasPrevious,
                hasNext = hasNext,
                onPrevious = ::goPrevious,
                onNext = ::goNext,
                onClose = onClose
            )
        }
    }
}

@kotlin.OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PhotoViewerView(
    asset: MediaAsset,
    indexLabel: String,
    isShuffleEnabled: Boolean,
    showOverlay: Boolean,
    onShowOverlayChange: (Boolean) -> Unit,
    imageLoader: ImageLoader,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    val currentOnNext by rememberUpdatedState(onNext)

    LaunchedEffect(asset.id, isShuffleEnabled) {
        if (isShuffleEnabled && hasNext) {
            delay(6000)
            currentOnNext()
        }
    }

    LaunchedEffect(asset.id, showOverlay) {
        if (showOverlay) {
            delay(3500)
            onShowOverlayChange(false)
        }
    }

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    when (keyEvent.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            if (hasPrevious) onPrevious()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (hasNext) onNext()
                            true
                        }
                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_DPAD_UP,
                        KeyEvent.KEYCODE_DPAD_DOWN,
                        KeyEvent.KEYCODE_MENU -> {
                            onShowOverlayChange(!showOverlay)
                            true
                        }
                        KeyEvent.KEYCODE_BACK -> {
                            if (showOverlay) {
                                onShowOverlayChange(false)
                            } else {
                                onClose()
                            }
                            true
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
    ) {
        AsyncImage(
            model = asset.previewUrl,
            imageLoader = imageLoader,
            contentDescription = asset.fileName,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        AnimatedVisibility(
            visible = showOverlay,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)
                        )
                    )
                    .padding(horizontal = 36.dp, vertical = 24.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = asset.fileName,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = asset.createdAt.take(10),
                        color = ImmichColors.TextSecondary,
                        fontSize = 13.sp
                    )
                }
                Text(
                    text = "$indexLabel  •  ◀ / ▶ para navegar",
                    color = ImmichColors.TextSecondary,
                    fontSize = 14.sp
                )
            }
        }
    }
}

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun VideoPlayerView(
    asset: MediaAsset,
    indexLabel: String,
    isLoopEnabled: Boolean,
    isShuffleEnabled: Boolean,
    showControls: Boolean,
    onShowControlsChange: (Boolean) -> Unit,
    onToggleLoop: () -> Unit,
    onToggleShuffle: () -> Unit,
    dataSourceFactory: OkHttpDataSource.Factory,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(true) }
    var controlsTrigger by remember { mutableIntStateOf(0) }
    var triedFallbackOriginal by remember(asset.id) { mutableStateOf(false) }
    var currentPosMs by remember(asset.id) { mutableLongStateOf(0L) }
    var durationMs by remember(asset.id) { mutableLongStateOf(0L) }

    val currentShuffleEnabled by rememberUpdatedState(isShuffleEnabled)
    val currentHasNext by rememberUpdatedState(hasNext)
    val currentOnNext by rememberUpdatedState(onNext)

    val containerFocus = remember { FocusRequester() }
    val playButtonFocus = remember { FocusRequester() }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }

    val exoPlayer = remember(context, dataSourceFactory) {
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
    }

    LaunchedEffect(asset.id) {
        triedFallbackOriginal = false
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        exoPlayer.repeatMode = if (isLoopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        exoPlayer.setMediaItem(MediaItem.fromUri(asset.videoPlaybackUrl))
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    LaunchedEffect(isLoopEnabled) {
        exoPlayer.repeatMode = if (isLoopEnabled) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    DisposableEffect(exoPlayer, asset.id) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                playerViewRef?.post {
                    playerViewRef?.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    playerViewRef?.requestLayout()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && currentShuffleEnabled && currentHasNext) {
                    currentOnNext()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (!triedFallbackOriginal) {
                    triedFallbackOriginal = true
                    exoPlayer.stop()
                    exoPlayer.clearMediaItems()
                    exoPlayer.setMediaItem(MediaItem.fromUri(asset.originalUrl))
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer) {
        while (true) {
            currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            delay(500)
        }
    }

    LaunchedEffect(showControls) {
        delay(80)
        if (showControls) {
            runCatching { playButtonFocus.requestFocus() }
        } else {
            runCatching { containerFocus.requestFocus() }
        }
    }

    LaunchedEffect(showControls, controlsTrigger) {
        if (showControls) {
            delay(5000)
            onShowControlsChange(false)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(containerFocus)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) {
                    val code = keyEvent.nativeKeyEvent.keyCode
                    if (code == KeyEvent.KEYCODE_BACK) {
                        if (showControls) {
                            onShowControlsChange(false)
                        } else {
                            onClose()
                        }
                        return@onPreviewKeyEvent true
                    }
                    if (code == KeyEvent.KEYCODE_MEDIA_NEXT) {
                        if (hasNext) onNext()
                        return@onPreviewKeyEvent true
                    }
                    if (code == KeyEvent.KEYCODE_MEDIA_PREVIOUS) {
                        if (hasPrevious) onPrevious()
                        return@onPreviewKeyEvent true
                    }
                    if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        onShowControlsChange(true)
                        controlsTrigger++
                        return@onPreviewKeyEvent true
                    }
                    if (!showControls) {
                        when (code) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                if (hasPrevious) onPrevious()
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                if (hasNext) onNext()
                                return@onPreviewKeyEvent true
                            }
                            KeyEvent.KEYCODE_DPAD_CENTER,
                            KeyEvent.KEYCODE_ENTER,
                            KeyEvent.KEYCODE_DPAD_UP,
                            KeyEvent.KEYCODE_DPAD_DOWN,
                            KeyEvent.KEYCODE_MENU -> {
                                onShowControlsChange(true)
                                controlsTrigger++
                                return@onPreviewKeyEvent true
                            }
                        }
                    } else {
                        controlsTrigger++
                    }
                }
                false
            }
    ) {
        key(asset.id) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setKeepContentOnPlayerReset(false)
                        keepScreenOn = true
                        isFocusable = false
                        isFocusableInTouchMode = false
                        playerViewRef = this
                    }
                },
                update = { view ->
                    playerViewRef = view
                    view.player = exoPlayer
                    view.resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    view.keepScreenOn = isPlaying
                },
                onRelease = { view ->
                    view.player = null
                    if (playerViewRef === view) {
                        playerViewRef = null
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Indicador discreto cuando Loop o Aleatorio están activos y los controles están ocultos
        if ((isLoopEnabled || isShuffleEnabled) && !showControls) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(24.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (isShuffleEnabled) Icons.Default.Shuffle else Icons.Default.RepeatOne,
                    contentDescription = if (isShuffleEnabled) "Aleatorio activo" else "Loop activo",
                    tint = if (isShuffleEnabled) ImmichColors.Secondary else ImmichColors.Success,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (isShuffleEnabled) "Aleatorio" else "Loop ∞",
                    color = Color.White,
                    fontSize = 12.sp
                )
            }
        }

        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Cabecera superior
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 36.dp, vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = asset.fileName,
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$indexLabel  •  ${formatTimeMs(currentPosMs)} / ${formatTimeMs(durationMs)}",
                            color = ImmichColors.TextSecondary,
                            fontSize = 14.sp
                        )
                    }
                    OutlinedButton(onClick = onClose) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Salir",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Volver")
                    }
                }

                // Barra inferior flotante estilo cinema glass
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 40.dp, vertical = 28.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xD910141E))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp))
                        .padding(horizontal = 28.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Barra de progreso con tiempos
                    val progress = if (durationMs > 0L) (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = formatTimeMs(currentPosMs),
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 12.sp
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(Color.White.copy(alpha = 0.2f))
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(progress)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(ImmichColors.Primary)
                            )
                        }
                        Text(
                            text = formatTimeMs(durationMs),
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 12.sp
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                controlsTrigger++
                                onPrevious()
                            },
                            enabled = hasPrevious
                        ) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Anterior")
                        }

                        Button(
                            onClick = {
                                controlsTrigger++
                                if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                            },
                            modifier = Modifier.focusRequester(playButtonFocus)
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlaying) "Pausar" else "Reproducir"
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isPlaying) "Pausar" else "Reproducir")
                        }

                        OutlinedButton(
                            onClick = {
                                controlsTrigger++
                                onNext()
                            },
                            enabled = hasNext
                        ) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Siguiente")
                        }

                        Spacer(modifier = Modifier.width(8.dp))

                        // Toggle de Reproducción Aleatoria (desactiva Loop automáticamente)
                        if (isShuffleEnabled) {
                            Button(
                                onClick = {
                                    controlsTrigger++
                                    onToggleShuffle()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shuffle,
                                    contentDescription = "Reproducción aleatoria activada",
                                    tint = ImmichColors.Secondary
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Aleatorio: ON")
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    controlsTrigger++
                                    onToggleShuffle()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Shuffle,
                                    contentDescription = "Activar reproducción aleatoria"
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Aleatorio")
                            }
                        }

                        // Toggle de Loop Indefinido (desactiva Aleatorio automáticamente)
                        if (isLoopEnabled) {
                            Button(
                                onClick = {
                                    controlsTrigger++
                                    onToggleLoop()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.RepeatOne,
                                    contentDescription = "Loop indefinido activado",
                                    tint = ImmichColors.Success
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Loop ∞: ON")
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    controlsTrigger++
                                    onToggleLoop()
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Repeat,
                                    contentDescription = "Activar loop indefinido"
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Loop ∞")
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatTimeMs(ms: Long): String {
    val totalSeconds = ms / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}
