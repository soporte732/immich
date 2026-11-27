package com.immich.tv

import android.app.Application
import android.content.Context
import androidx.media3.datasource.okhttp.OkHttpDataSource
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.immich.tv.data.local.AccountStorage
import com.immich.tv.data.remote.ImmichClientFactory
import com.immich.tv.data.repository.AccountRepository
import com.immich.tv.data.repository.MediaRepository
import com.immich.tv.domain.model.AccountProfile
import okio.Path.Companion.toOkioPath

class AppContainer(private val context: Context) {
    val clientFactory = ImmichClientFactory()
    val accountStorage = AccountStorage(context)
    val accountRepository = AccountRepository(accountStorage, clientFactory)
    val mediaRepository = MediaRepository(clientFactory)

    fun createImageLoader(account: AccountProfile?): ImageLoader {
        val okHttp = clientFactory.createOkHttpClient(account)
        return ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { okHttp }))
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("coil_tv_cache").toOkioPath())
                    .maxSizeBytes(150L * 1024L * 1024L)
                    .build()
            }
            .build()
    }

    fun createVideoDataSourceFactory(account: AccountProfile?): OkHttpDataSource.Factory {
        val okHttp = clientFactory.createOkHttpClient(account)
        return OkHttpDataSource.Factory(okHttp)
    }
}

class ImmichTvApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
    }
}
