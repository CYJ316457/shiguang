package com.shiguang.baby

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.shiguang.baby.data.baidu.BaiduAuthRepository
import com.shiguang.baby.data.baidu.BaiduPanClient
import com.shiguang.baby.data.baidu.BaiduTokenStore
import com.shiguang.baby.data.database.AppDatabase
import com.shiguang.baby.data.repository.BabyRepository
import com.shiguang.baby.data.repository.MediaRepository
import com.shiguang.baby.data.sync.SyncCoordinator

class ShiGuangApp : Application(), ImageLoaderFactory {

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .build()
    }

    lateinit var babyRepository: BabyRepository
        private set
    lateinit var mediaRepository: MediaRepository
        private set
    lateinit var baiduAuthRepository: BaiduAuthRepository
        private set
    lateinit var baiduPanClient: BaiduPanClient
        private set
    lateinit var syncCoordinator: SyncCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this

        val database = AppDatabase.getInstance(this)
        babyRepository = BabyRepository(database.babyInfoDao())
        mediaRepository = MediaRepository(database.mediaItemDao(), this)

        val tokenStore = BaiduTokenStore(this)
        baiduAuthRepository = BaiduAuthRepository(this, tokenStore)
        baiduPanClient = BaiduPanClient(baiduAuthRepository)
        syncCoordinator = SyncCoordinator(
            context = this,
            auth = baiduAuthRepository,
            pan = baiduPanClient,
            babyRepository = babyRepository,
            mediaRepository = mediaRepository
        )
    }

    companion object {
        lateinit var instance: ShiGuangApp
            private set
    }
}
