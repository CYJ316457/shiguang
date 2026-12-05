package com.shiguang.baby.data.update

import android.content.Context
import android.os.Build
import androidx.annotation.MainThread
import com.shiguang.baby.domain.update.AppUpdateState
import com.shiguang.baby.domain.update.UpdatePhase
import com.shiguang.baby.domain.update.UpdatePolicy
import com.shiguang.baby.domain.update.UpdateRetry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/** 操作在主线程串行调度；网络、校验和文件访问在 IO 线程执行。 */
class UpdateCoordinator(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val store = UpdateStateStore(context.applicationContext)
    private val client = GitHubReleaseClient(store)
    private val downloader = ApkDownloader()
    private val verifier = ApkVerifier(context.applicationContext)
    private val mutex = Mutex()
    private var job: Job? = null
    private val mutableState = MutableStateFlow(AppUpdateState())
    val state = mutableState.asStateFlow()

    init { restore() }

    @MainThread
    fun restore() {
        if (job?.isActive == true) return
        job = scope.launch {
            mutex.withLock {
                mutableState.value = AppUpdateState(UpdatePhase.RESTORING)
                try {
                    mutableState.value = withContext(Dispatchers.IO) {
                        val task = store.readTask()
                        if (task == null) {
                            store.clearTask()
                            store.cleanFiles()
                            return@withContext AppUpdateState(UpdatePhase.IDLE)
                        }
                        val release = task.release
                        val phase = UpdatePolicy.phase(release, verifier.installed(), Build.VERSION.SDK_INT)
                        val expired = System.currentTimeMillis() - task.savedAt > 7L * 24 * 60 * 60 * 1000
                        if (expired || phase != UpdatePhase.AVAILABLE) {
                            store.clearTask()
                            store.cleanFiles()
                            return@withContext AppUpdateState(UpdatePhase.IDLE)
                        }
                        if (!task.ready) {
                            store.cleanFiles()
                            store.clearTask()
                            return@withContext AppUpdateState(UpdatePhase.AVAILABLE, release, message = "上次下载已中断，请重新下载")
                        }
                        store.cleanFiles(keep = release.fileName)
                        try {
                            verifier.verify(store.file(release), release)
                            AppUpdateState(UpdatePhase.READY, release, message = "安装包已就绪")
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            store.file(release).delete()
                            store.clearTask()
                            AppUpdateState(UpdatePhase.FAILED, release, message = updateError(error), retry = UpdateRetry.DOWNLOAD)
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    mutableState.value = AppUpdateState(UpdatePhase.FAILED, message = updateError(error), retry = UpdateRetry.RESTORE)
                }
            }
        }
    }

    @MainThread
    fun check() {
        if (job?.isActive == true || mutex.isLocked) return
        job = scope.launch {
            mutex.withLock {
                val previous = state.value
                mutableState.value = AppUpdateState(UpdatePhase.CHECKING)
                try {
                    val result = withContext(Dispatchers.IO) { client.latest() }
                    mutableState.value = withContext(Dispatchers.IO) {
                        val availability = UpdatePolicy.phase(result.release, verifier.installed(), Build.VERSION.SDK_INT)
                        val task = store.readTask()
                        val reusable = task?.takeIf { it.ready }?.let {
                            UpdatePolicy.reuseDownloadedRelease(result.release, it.release)
                        }
                        var release = result.release
                        val phase = if (availability == UpdatePhase.AVAILABLE && reusable != null) {
                            try {
                                verifier.verify(store.file(reusable), reusable)
                                release = reusable
                                UpdatePhase.READY
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { availability }
                        } else availability
                        AppUpdateState(phase, release, checkedAt = result.checkedAt)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    // 联网检查失败不撤销已完成的下载；安装入口仍会重新校验本地文件。
                    mutableState.value = previous.copy(
                        phase = if (previous.phase == UpdatePhase.READY) UpdatePhase.READY else UpdatePhase.FAILED,
                        message = if (previous.phase == UpdatePhase.READY) {
                            "${updateError(error)}。已下载的安装包仍可继续安装。"
                        } else updateError(error),
                        retry = UpdateRetry.CHECK
                    )
                }
            }
        }
    }

    @MainThread
    fun download() {
        if (job?.isActive == true || mutex.isLocked) return
        val release = state.value.release ?: return
        if (state.value.phase !in setOf(UpdatePhase.AVAILABLE, UpdatePhase.FAILED)) return
        job = scope.launch {
            mutex.withLock {
                mutableState.value = state.value.copy(phase = UpdatePhase.DOWNLOADING, downloadedBytes = 0, message = null)
                try {
                    withContext(Dispatchers.IO) {
                        store.cleanFiles()
                        store.saveTask(release, ready = false)
                    }
                    downloader.download(release, store.partial(release)) { bytes ->
                        // 同一任务在锁内执行，取消完成前不接受新任务。
                        mutableState.value = mutableState.value.copy(downloadedBytes = bytes)
                    }
                    mutableState.value = state.value.copy(phase = UpdatePhase.VERIFYING)
                    withContext(Dispatchers.IO) {
                        verifier.verify(store.partial(release), release, checkHash = false)
                        coroutineContext.ensureActive()
                        if (!store.partial(release).renameTo(store.file(release))) {
                            throw java.io.IOException("无法保存安装包")
                        }
                        store.saveTask(release, ready = true)
                    }
                    mutableState.value = state.value.copy(phase = UpdatePhase.READY, message = "下载完成，可以安装")
                } catch (error: CancellationException) {
                    withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                        store.partial(release).delete()
                        store.file(release).delete()
                        store.clearTask()
                    }
                    mutableState.value = AppUpdateState(UpdatePhase.AVAILABLE, release, message = "下载已取消")
                } catch (error: Exception) {
                    withContext(Dispatchers.IO) {
                        store.partial(release).delete()
                        store.file(release).delete()
                        store.clearTask()
                    }
                    mutableState.value = AppUpdateState(UpdatePhase.FAILED, release, message = updateError(error), retry = UpdateRetry.DOWNLOAD)
                }
            }
        }
    }

    @MainThread
    fun cancelDownload() {
        if (state.value.phase == UpdatePhase.DOWNLOADING) job?.cancel()
    }

    @MainThread
    fun retry() = when (state.value.retry) {
        UpdateRetry.CHECK -> check()
        UpdateRetry.DOWNLOAD -> download()
        UpdateRetry.RESTORE -> restore()
    }

    /** 从前台用户点击调用；返回前再次校验，切页取消不会导致自动启动安装器。 */
    @MainThread
    suspend fun prepareInstall(): File? {
        if (!mutex.tryLock()) return null
        val before = state.value
        try {
            val release = before.release ?: return null
            if (before.phase != UpdatePhase.READY) return null
            mutableState.value = before.copy(phase = UpdatePhase.VERIFYING, message = null)
            verifier.verify(store.file(release), release)
            mutableState.value = before.copy(message = null)
            return store.file(release)
        } catch (error: CancellationException) {
            mutableState.value = before
            throw error
        } catch (error: Exception) {
            mutableState.value = before.copy(phase = UpdatePhase.FAILED, message = updateError(error), retry = UpdateRetry.DOWNLOAD)
            return null
        } finally {
            mutex.unlock()
        }
    }
}
