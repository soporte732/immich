package com.immich.tv

import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.immich.tv.domain.model.MediaAsset
import com.immich.tv.ui.accounts.AccountSelectorScreen
import com.immich.tv.ui.accounts.AddAccountScreen
import com.immich.tv.ui.gallery.GalleryController
import com.immich.tv.ui.gallery.GalleryScreen
import com.immich.tv.ui.theme.ImmichTvTheme
import com.immich.tv.ui.viewer.MediaViewerScreen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random

private const val INACTIVITY_LOCK_MS = 5 * 60 * 1000L

private sealed interface ScreenRoute {
    data object AccountSelector : ScreenRoute
    data object AddAccount : ScreenRoute
    data object Gallery : ScreenRoute
    data class Viewer(val assets: List<MediaAsset>, val index: Int, val forceShuffle: Boolean = false) : ScreenRoute
}

class MainActivity : ComponentActivity() {
    private val lastInteractionMs = MutableStateFlow(System.currentTimeMillis())

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        lastInteractionMs.value = System.currentTimeMillis()
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        lastInteractionMs.value = System.currentTimeMillis()
        return super.dispatchTouchEvent(ev)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val container = (application as ImmichTvApp).container
        setContent {
            val lightMode by container.accountRepository.lightMode.collectAsState()
            ImmichTvTheme(lightMode = lightMode) {
                ImmichTvRoot(
                    container = container,
                    lightMode = lightMode,
                    lastInteractionMs = lastInteractionMs
                )
            }
        }
    }
}

@Composable
private fun ImmichTvRoot(
    container: AppContainer,
    lightMode: Boolean,
    lastInteractionMs: MutableStateFlow<Long>
) {
    val accounts by container.accountRepository.accounts.collectAsState()
    val activeAccount by container.accountRepository.activeAccount.collectAsState(
        initial = container.accountRepository.getActiveAccountSnapshot()
    )
    val defaultVideoLoop by container.accountRepository.defaultVideoLoop.collectAsState()
    val defaultShuffle by container.accountRepository.defaultShuffle.collectAsState()
    val gridSize by container.accountRepository.gridSizePreset.collectAsState()
    val autoLockEnabled by container.accountRepository.autoLockEnabled.collectAsState()

    val initialVisible = remember { accounts.filterNot { it.isHidden } }
    var currentRoute by remember {
        if (initialVisible.size == 1 && !initialVisible.first().hasPin) {
            container.accountRepository.switchAccount(initialVisible.first().id)
            mutableStateOf<ScreenRoute>(ScreenRoute.Gallery)
        } else {
            mutableStateOf<ScreenRoute>(ScreenRoute.AccountSelector)
        }
    }

    val scope = rememberCoroutineScope()
    val galleryController = remember { GalleryController(container.mediaRepository, scope) }
    val galleryState by galleryController.state.collectAsState()

    val imageLoader = remember(activeAccount?.id, activeAccount?.credential) {
        container.createImageLoader(activeAccount)
    }
    val videoDataSourceFactory = remember(activeAccount?.id, activeAccount?.credential) {
        container.createVideoDataSourceFactory(activeAccount)
    }

    LaunchedEffect(activeAccount?.id) {
        val acc = activeAccount
        if (acc != null) {
            galleryController.bindAccount(acc)
        }
    }

    // Bloqueo automático tras 5 minutos de inactividad en cuentas con PIN
    LaunchedEffect(currentRoute, activeAccount?.id, activeAccount?.hasPin, autoLockEnabled) {
        val needsLock = (currentRoute is ScreenRoute.Gallery || currentRoute is ScreenRoute.Viewer) &&
            activeAccount?.hasPin == true &&
            autoLockEnabled
        if (needsLock) {
            lastInteractionMs.value = System.currentTimeMillis()
            while (true) {
                delay(5_000L)
                if (System.currentTimeMillis() - lastInteractionMs.value >= INACTIVITY_LOCK_MS) {
                    currentRoute = ScreenRoute.AccountSelector
                    break
                }
            }
        }
    }

    when (val route = currentRoute) {
        ScreenRoute.AccountSelector -> {
            AccountSelectorScreen(
                accounts = accounts,
                onSelectAccount = { selected ->
                    container.accountRepository.switchAccount(selected.id)
                    currentRoute = ScreenRoute.Gallery
                },
                onAddAccount = {
                    currentRoute = ScreenRoute.AddAccount
                },
                onDeleteAccount = { target ->
                    scope.launch {
                        container.accountRepository.logoutAndRemoveAccount(target.id)
                    }
                },
                onVerifyPin = { account, pin ->
                    container.accountRepository.verifyAccountPin(account, pin)
                },
                onSetAccountPin = { account, pin ->
                    container.accountRepository.setAccountPin(account.id, pin)
                },
                onToggleHidden = { account, hidden ->
                    container.accountRepository.setAccountHidden(account.id, hidden)
                }
            )
        }

        ScreenRoute.AddAccount -> {
            BackHandler {
                currentRoute = ScreenRoute.AccountSelector
            }
            AddAccountScreen(
                accountRepository = container.accountRepository,
                onAccountAdded = {
                    currentRoute = ScreenRoute.Gallery
                },
                onCancel = {
                    currentRoute = ScreenRoute.AccountSelector
                }
            )
        }

        ScreenRoute.Gallery -> {
            val acc = activeAccount
            if (acc == null) {
                currentRoute = ScreenRoute.AccountSelector
            } else {
                BackHandler(enabled = galleryState.selectedAlbum != null) {
                    galleryController.closeAlbum()
                }
                GalleryScreen(
                    account = acc,
                    imageLoader = imageLoader,
                    uiState = galleryState,
                    defaultVideoLoop = defaultVideoLoop,
                    defaultShuffle = defaultShuffle,
                    gridSize = gridSize,
                    lightMode = lightMode,
                    autoLockEnabled = autoLockEnabled,
                    onSelectTab = galleryController::selectTab,
                    onOpenAlbum = galleryController::openAlbum,
                    onCloseAlbum = galleryController::closeAlbum,
                    onOpenAsset = { list, index ->
                        currentRoute = ScreenRoute.Viewer(list, index, forceShuffle = false)
                    },
                    onPlayShuffle = { list ->
                        if (list.isNotEmpty()) {
                            container.accountRepository.setDefaultShuffle(true)
                            currentRoute = ScreenRoute.Viewer(
                                assets = list,
                                index = Random.nextInt(list.size),
                                forceShuffle = true
                            )
                        }
                    },
                    onLoadMore = galleryController::loadMoreIfAvailable,
                    onRefresh = galleryController::refresh,
                    onToggleDefaultLoop = {
                        container.accountRepository.setDefaultVideoLoop(!defaultVideoLoop)
                    },
                    onToggleDefaultShuffle = {
                        container.accountRepository.setDefaultShuffle(!defaultShuffle)
                    },
                    onCycleGridSize = {
                        container.accountRepository.cycleGridSizePreset()
                    },
                    onToggleLightMode = {
                        container.accountRepository.setLightMode(!lightMode)
                    },
                    onToggleAutoLock = {
                        container.accountRepository.setAutoLockEnabled(!autoLockEnabled)
                    },
                    onSwitchAccount = {
                        currentRoute = ScreenRoute.AccountSelector
                    }
                )
            }
        }

        is ScreenRoute.Viewer -> {
            MediaViewerScreen(
                assets = route.assets,
                initialIndex = route.index,
                defaultVideoLoop = defaultVideoLoop,
                defaultShuffle = route.forceShuffle || defaultShuffle,
                imageLoader = imageLoader,
                videoDataSourceFactory = videoDataSourceFactory,
                onClose = {
                    currentRoute = ScreenRoute.Gallery
                }
            )
        }
    }
}
