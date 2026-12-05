package com.shiguang.baby

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import com.shiguang.baby.data.baidu.BaiduAuthRepository
import com.shiguang.baby.data.baidu.BaiduPanClient
import com.shiguang.baby.data.baidu.BaiduTokenStore
import com.shiguang.baby.data.database.AppDatabase
import com.shiguang.baby.data.p2p.AndroidP2pLocalStore
import com.shiguang.baby.data.p2p.FileTrustedDeviceStore
import com.shiguang.baby.data.p2p.P2pSyncEngine
import com.shiguang.baby.data.p2p.TrustedDeviceStore
import com.shiguang.baby.data.repository.BabyRepository
import com.shiguang.baby.data.repository.MediaRepository
import com.shiguang.baby.data.sync.DeleteLogStore
import com.shiguang.baby.data.sync.SyncCoordinator
import com.shiguang.baby.data.update.UpdateCoordinator
import com.shiguang.baby.widget.WidgetRefreshScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ShiGuangApp : Application(), ImageLoaderFactory {

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(VideoFrameDecoder.Factory())
            }
            // 列表滚动优先流畅：允许硬件位图、跨淡入关闭由请求侧控制
            .allowHardware(true)
            .crossfade(false)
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
    lateinit var p2pSyncEngine: P2pSyncEngine
        private set
    lateinit var trustedDeviceStore: TrustedDeviceStore
        private set
    lateinit var updateCoordinator: UpdateCoordinator
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this

        val database = AppDatabase.getInstance(this)
        val requestWidgetRefresh = { WidgetRefreshScheduler.request(this) }
        val deleteLogStore = DeleteLogStore(java.io.File(filesDir, "sync/delete_log.json")) { error ->
            android.util.Log.e("ShiGuangApp", "删除日志写盘失败，墓碑可能丢失", error)
        }
        babyRepository = BabyRepository(database.babyInfoDao(), requestWidgetRefresh)
        mediaRepository = MediaRepository(database.mediaItemDao(), this, requestWidgetRefresh, deleteLogStore)

        val tokenStore = BaiduTokenStore(this)
        baiduAuthRepository = BaiduAuthRepository(this, tokenStore)
        baiduPanClient = BaiduPanClient(baiduAuthRepository)
        syncCoordinator = SyncCoordinator(
            context = this,
            auth = baiduAuthRepository,
            pan = baiduPanClient,
            babyRepository = babyRepository,
            mediaRepository = mediaRepository,
            deleteLogStore = deleteLogStore
        )

        val p2pLocalStore = AndroidP2pLocalStore(
            this, mediaRepository, babyRepository, deleteLogStore
        )
        trustedDeviceStore = FileTrustedDeviceStore(
            java.io.File(filesDir, "sync/trusted_devices.json")
        ) { error ->
            android.util.Log.e("ShiGuangApp", "信任设备写盘失败", error)
        }
        p2pSyncEngine = P2pSyncEngine(p2pLocalStore, trustedDeviceStore)
        updateCoordinator = UpdateCoordinator(this)

        // 回填存量数据的 content_hash（老版本可能为 null，去重依赖该字段）；幂等，逐行跳过已有值
        applicationScope.launch {
            runCatching { mediaRepository.ensureContentHashes() }
        }
    }

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    companion object {
        lateinit var instance: ShiGuangApp
            private set
    }
}
