package com.shiguang.baby.data.sync

import android.content.Context
import android.net.Uri
import android.provider.Settings
import com.shiguang.baby.BuildConfig
import com.shiguang.baby.data.baidu.BaiduAuthRepository
import com.shiguang.baby.data.baidu.BaiduPanClient
import com.shiguang.baby.data.repository.BabyRepository
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.data.repository.MediaRepository
import com.shiguang.baby.domain.model.BabyInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.sync.DeleteLogPlanner
import com.shiguang.baby.domain.sync.MergePlan
import com.shiguang.baby.domain.sync.NeedLoginException
import com.shiguang.baby.domain.sync.REMOTE_FILES
import com.shiguang.baby.domain.sync.REMOTE_LATEST
import com.shiguang.baby.domain.sync.RemoteSyncSnapshot
import com.shiguang.baby.domain.sync.SYNC_FORMAT_VERSION
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncConflict
import com.shiguang.baby.domain.sync.SyncManifest
import com.shiguang.baby.domain.sync.SyncMediaEntry
import com.shiguang.baby.domain.sync.SyncMediaIndex
import com.shiguang.baby.domain.sync.SyncMerger
import com.shiguang.baby.domain.sync.SyncProgress
import com.shiguang.baby.domain.sync.SyncResultEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

class SyncCoordinator(
    private val context: Context,
    private val auth: BaiduAuthRepository,
    private val pan: BaiduPanClient,
    private val babyRepository: BabyRepository,
    private val mediaRepository: MediaRepository,
    private val deleteLogStore: DeleteLogStore? = null
) {
    private val prefs = context.getSharedPreferences("shiguang_sync", Context.MODE_PRIVATE)

    private val snapshotBuilder = LocalSnapshotBuilder(context, mediaRepository, babyRepository)

    private val _progress = MutableStateFlow<SyncProgress>(SyncProgress.Idle)
    val progress: StateFlow<SyncProgress> = _progress.asStateFlow()

    private val resultNotifier = SyncResultNotifier()
    val resultEvents: Flow<SyncResultEvent> = resultNotifier.events

    private val _conflicts = MutableStateFlow<List<SyncConflict>>(emptyList())
    val conflicts: StateFlow<List<SyncConflict>> = _conflicts.asStateFlow()

    private val syncScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolveMutex = Mutex()
    private val syncLock = Any()
    private var syncJob: Job? = null

    fun lastSyncAt(): Long = prefs.getLong("last_sync_at", 0L)

    fun startSync(): Boolean = synchronized(syncLock) {
        if (syncJob?.isActive == true) return@synchronized false

        val job = syncScope.launch { sync() }
        syncJob = job
        job.invokeOnCompletion {
            synchronized(syncLock) {
                if (syncJob === job) {
                    syncJob = null
                }
            }
        }
        true
    }

    private suspend fun sync(): SyncProgress {
        if (!auth.isLoggedIn.value) {
            val failed = SyncProgress.Failed("请先登录百度网盘")
            return finish(failed)
        }
        return try {
            _progress.value = SyncProgress.Comparing
            mediaRepository.ensureContentHashes()
            pan.ensureAppFolders()

            val local = snapshotBuilder.build()
            val remote = loadRemoteSnapshot()
            val plan = SyncMerger.merge(local, remote)
            _conflicts.value = plan.conflicts

            // 远端删除：删除日志中远端仍存在的条目 → 删远端文件；已两边都没有 → 清日志
            // 注：计划内条目无论远端删除成败都不得进入 downloads，见下方 filterNot
            var remoteDeleted = 0
            val plannedDeleteUuids = mutableSetOf<String>()
            // 远端删除失败者：本轮发布索引时保留原索引条目，下轮 DeleteLogPlanner 仍见远端存在 → 重试删除，墓碑不被清
            val failedDeleteEntries = mutableListOf<SyncMediaEntry>()
            deleteLogStore?.let { logStore ->
                // 已知限制：百度通道不传播墓碑——纯百度多设备场景下，另一台未删除的设备
                // 下次同步会重新上传该条目（复活）；与局域网通道配合使用时删除持久。
                val deletePlan = DeleteLogPlanner.plan(logStore.all(), remote.media, local.media)
                // 计划内条目无论远端删除成败都不下载：成功者远端已消失，失败者留在日志下次重试；
                // 否则本地已删条目会被重新下载复活。
                plannedDeleteUuids += deletePlan.toDeleteRemote.map { it.uuid }
                for (entry in deletePlan.toDeleteRemote) {
                    if (pan.deleteFiles(listOf("$REMOTE_FILES/${entry.file}"))) {
                        remoteDeleted++
                    } else {
                        failedDeleteEntries += entry
                    }
                }
                logStore.clear(deletePlan.toClearLog)
                // 墓碑过期清理只针对「删除已完成」的条目：远端已无该 uuid（本轮已删成功）
                // 或本地恢复同名条目。远端仍存在（删除失败/其他设备重新上传）的墓碑必须保留，
                // 否则超过 TTL 后墓碑先消失，另一台设备下次同步会把已删媒体当新增传回来。
                val failedDeleteUuids = failedDeleteEntries.mapTo(mutableSetOf()) { it.uuid }
                val expired = DeleteLogPlanner.planExpired(
                    deleteLog = logStore.all(),
                    cutoff = System.currentTimeMillis() - TOMBSTONE_TTL_MS,
                    remotePresent = { uuid ->
                        uuid in remote.media && (uuid !in plannedDeleteUuids || uuid in failedDeleteUuids)
                    },
                    localUuids = local.media.keys
                )
                logStore.clear(expired)
            }

            var uploaded = 0
            val failedUploads = mutableSetOf<String>()
            var downloaded = 0

            // uploads
            val uploads = plan.toUpload
            uploads.forEachIndexed { index, entry ->
                _progress.value = SyncProgress.Uploading(index + 1, uploads.size, entry.uuid.take(8))
                val uri = local.localUriByUuid[entry.uuid]
                val file = if (uri.isNullOrBlank()) null else resolveLocalFile(uri)
                if (file == null || !file.exists()) {
                    failedUploads += entry.uuid // URI 失效或文件缺失：保持 dirty，下次同步重试
                    return@forEachIndexed
                }
                if (pan.uploadFile("$REMOTE_FILES/${entry.file}", file)) {
                    uploaded++
                } else {
                    failedUploads += entry.uuid
                }
            }

            // downloads
            val downloads = plan.toDownload.filterNot { it.uuid in plannedDeleteUuids }
            downloads.forEachIndexed { index, entry ->
                _progress.value = SyncProgress.Downloading(index + 1, downloads.size, entry.uuid.take(8))
                applyDownloadedMedia(entry)
                downloaded++
            }

            // meta remote wins
            for (entry in plan.metaRemoteWins) {
                applyRemoteMeta(entry)
            }

            // baby
            plan.babyToApplyRemote?.let { applyRemoteBaby(it) }

            val metadataPublished = SyncMerger.canPublishMetadata(plan)
            if (metadataPublished) {
                _progress.value = SyncProgress.WritingMeta
                publishRemotePackage(plan, failedUploads, failedDeleteEntries)
                // 只清真正进入索引的条目；上传失败者保持 dirty 以便下次重试
                for (uuid in local.media.keys) {
                    if (uuid !in failedUploads) mediaRepository.clearDirty(uuid)
                }
            }

            prefs.edit().putLong("last_sync_at", System.currentTimeMillis()).apply()
            val msg = buildString {
                append("同步完成：上传 ${uploaded}，下载 ${downloaded}")
                if (remoteDeleted > 0) append("，删除远端 ${remoteDeleted}")
                if (plan.conflicts.isNotEmpty()) append("，冲突 ${plan.conflicts.size} 条待处理")
            }
            val done = SyncProgress.Completed(uploaded, downloaded, plan.conflicts.size, msg)
            finish(done)
        } catch (e: BaiduAuthRepository.NeedBaiduLogin) {
            val failed = SyncProgress.Failed("登录已失效，请重新登录")
            finish(failed)
        } catch (e: NeedLoginException) {
            val failed = SyncProgress.Failed(e.message ?: "需要登录")
            finish(failed)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val failed = SyncProgress.Failed(e.message ?: "同步失败")
            finish(failed)
        }
    }

    private fun finish(progress: SyncProgress): SyncProgress {
        _progress.value = progress
        when (progress) {
            is SyncProgress.Completed -> resultNotifier.publish(SyncResultEvent.Completed(progress.message))
            is SyncProgress.Failed -> resultNotifier.publish(SyncResultEvent.Failed(progress.message))
            else -> Unit
        }
        return progress
    }

    /** 冲突「保留本地」：上传本地文件后同步改写远端索引条目，使下次合并 hash 一致而收敛。 */
    suspend fun resolveConflictKeepLocal(conflict: SyncConflict) {
        resolveMutex.withLock {
            synchronized(syncLock) {
                check(syncJob?.isActive != true) { "同步进行中，请稍后处理冲突" }
            }
            when (conflict.kind) {
                com.shiguang.baby.domain.sync.ConflictKind.MEDIA_CONTENT -> {
                    val local = conflict.localMedia ?: return
                    val item = mediaRepository.getByUuid(local.uuid) ?: return
                    val file = resolveLocalFile(item.uri) ?: return
                    if (!pan.uploadFile("$REMOTE_FILES/${local.file}", file)) {
                        throw IllegalStateException("本地文件上传失败，请稍后重试")
                    }
                    // 改写远端索引中该条目为本地方（hash/updatedAt/file 全量替换）
                    val indexText = pan.downloadText("$REMOTE_LATEST/media_index.json")
                    val index = if (indexText.isNullOrBlank()) {
                        SyncMediaIndex(SYNC_FORMAT_VERSION, emptyList())
                    } else {
                        SyncPackageCodec.decodeMediaIndex(indexText) // 损坏会抛出，由调用方呈现
                    }
                    val patched = index.items.filterNot { it.uuid == local.uuid } + local
                    if (!pan.uploadText(
                            "$REMOTE_LATEST/media_index.json",
                            SyncPackageCodec.encodeMediaIndex(SyncMediaIndex(SYNC_FORMAT_VERSION, patched))
                        )
                    ) {
                        throw IllegalStateException("远端索引写入失败，请稍后重试")
                    }
                    mediaRepository.updateSyncMeta(
                        uuid = local.uuid,
                        contentHash = local.contentHash,
                        remoteFsId = item.remoteFsId,
                        syncDirty = false,
                        updatedAt = System.currentTimeMillis()
                    )
                }
                com.shiguang.baby.domain.sync.ConflictKind.BABY_BIRTH_DATE -> {
                    // 原实现是空操作（永不收敛）；现直接把本地 baby 写上远端
                    val current = babyRepository.getBabyInfoOnce() ?: return
                    val syncBaby = SyncBaby(
                        uuid = current.uuid.ifBlank { conflict.uuid },
                        name = current.name,
                        birthDate = current.birthDate,
                        avatarFile = null,
                        createdAt = current.createdAt,
                        updatedAt = System.currentTimeMillis()
                    )
                    if (!pan.uploadText("$REMOTE_LATEST/baby.json", SyncPackageCodec.encodeBaby(syncBaby))) {
                        throw IllegalStateException("宝宝信息写入远端失败，请稍后重试")
                    }
                }
            }
            _conflicts.value = _conflicts.value.filterNot { it.uuid == conflict.uuid && it.kind == conflict.kind }
        }
    }

    suspend fun resolveConflictKeepRemote(conflict: SyncConflict) {
        when (conflict.kind) {
            com.shiguang.baby.domain.sync.ConflictKind.MEDIA_CONTENT -> {
                val remote = conflict.remoteMedia ?: return
                applyDownloadedMedia(remote)
            }
            com.shiguang.baby.domain.sync.ConflictKind.BABY_BIRTH_DATE -> {
                conflict.remoteBaby?.let { applyRemoteBaby(it) }
            }
        }
        _conflicts.value = _conflicts.value.filterNot { it.uuid == conflict.uuid && it.kind == conflict.kind }
    }

    private suspend fun loadRemoteSnapshot(): RemoteSyncSnapshot {
        val manifestText = pan.downloadText("$REMOTE_LATEST/manifest.json")
        val babyText = pan.downloadText("$REMOTE_LATEST/baby.json")
        val indexText = pan.downloadText("$REMOTE_LATEST/media_index.json")
        // 文件缺失 = 首次同步（合法的空远端）；存在但解析失败 = 损坏，必须中止：
        // 否则空远端会让合并器把全部本地判为 toUpload 并覆盖网盘索引，其他设备条目丢失。
        val manifest = manifestText?.let {
            runCatching { SyncPackageCodec.decodeManifest(it) }.getOrElse { e ->
                throw IllegalStateException("远端 manifest.json 损坏，已中止同步以保护数据", e)
            }
        }
        if (manifest != null && manifest.formatVersion > SYNC_FORMAT_VERSION) {
            throw IllegalStateException("网盘备份由更新版本的 App 创建，请升级后再同步")
        }
        val baby = babyText?.let {
            runCatching { SyncPackageCodec.decodeBaby(it) }.getOrElse { e ->
                throw IllegalStateException("远端 baby.json 损坏，已中止同步以保护数据", e)
            }
        }
        val index = indexText?.let {
            runCatching { SyncPackageCodec.decodeMediaIndex(it) }.getOrElse { e ->
                throw IllegalStateException("远端 media_index.json 损坏，已中止同步以保护数据", e)
            }
        }
        val media = index?.items?.associateBy { it.uuid } ?: emptyMap()
        return RemoteSyncSnapshot(manifest, baby, media)
    }

    private suspend fun applyDownloadedMedia(entry: SyncMediaEntry) {
        val ext = entry.file.substringAfterLast('.', MediaFileHelper.getExtension(entry.mimeType).removePrefix("."))
        val extension = if (ext.startsWith(".")) ext else ".$ext"
        val mediaType = entry.mediaTypeEnum()
        val subDir = when (mediaType) {
            MediaType.VIDEO -> "Movies"
            MediaType.AUDIO -> "Music"
            MediaType.PHOTO -> "Pictures"
        }
        val dir = File(context.filesDir, subDir)
        if (!dir.exists()) dir.mkdirs()
        val dest = File(dir, "SYNC_${entry.uuid}$extension")
        val remotePath = "$REMOTE_FILES/${entry.file}"
        val ok = pan.downloadToFile(remotePath, dest)
        if (!ok) throw Exception("下载失败: ${entry.uuid}")
        val uri = MediaFileHelper.toFileProviderUri(context, dest).toString()
        val existing = mediaRepository.getByUuid(entry.uuid)
        val item = MediaItem(
            id = existing?.id ?: 0,
            uuid = entry.uuid,
            uri = uri,
            mediaType = mediaType,
            takenAt = entry.takenAt,
            createdAt = entry.createdAt,
            updatedAt = entry.updatedAt,
            mimeType = entry.mimeType,
            fileSize = if (entry.fileSize > 0) entry.fileSize else dest.length(),
            durationMs = entry.durationMs,
            thumbnailUri = existing?.thumbnailUri,
            babyId = existing?.babyId ?: 0,
            note = entry.note,
            timeSource = entry.timeSourceEnum(),
            contentHash = entry.contentHash,
            remoteFsId = existing?.remoteFsId,
            motionVideoOffset = entry.motionVideoOffset ?: existing?.motionVideoOffset,
            motionVideoLength = entry.motionVideoLength ?: existing?.motionVideoLength,
            syncDirty = false
        )
        if (existing != null && existing.uri != uri) {
            MediaFileHelper.deleteInternalUri(context, existing.uri)
        }
        mediaRepository.upsertFromSync(item)
    }

    private suspend fun applyRemoteMeta(entry: SyncMediaEntry) {
        val existing = mediaRepository.getByUuid(entry.uuid) ?: return
        mediaRepository.upsertFromSync(
            existing.copy(
                takenAt = entry.takenAt,
                updatedAt = entry.updatedAt,
                note = entry.note,
                timeSource = entry.timeSourceEnum(),
                contentHash = entry.contentHash ?: existing.contentHash,
                durationMs = entry.durationMs ?: existing.durationMs,
                mimeType = entry.mimeType.ifBlank { existing.mimeType },
                fileSize = if (entry.fileSize > 0) entry.fileSize else existing.fileSize,
                motionVideoOffset = entry.motionVideoOffset ?: existing.motionVideoOffset,
                motionVideoLength = entry.motionVideoLength ?: existing.motionVideoLength,
                syncDirty = false
            )
        )
    }

    private suspend fun applyRemoteBaby(remote: SyncBaby) {
        val existing = babyRepository.getBabyInfoOnce()
        babyRepository.upsertFromSync(
            BabyInfo(
                id = existing?.id ?: 0,
                uuid = remote.uuid,
                name = remote.name,
                birthDate = remote.birthDate,
                avatarUri = existing?.avatarUri,
                createdAt = remote.createdAt,
                updatedAt = remote.updatedAt
            )
        )
    }

    private suspend fun publishRemotePackage(
        plan: MergePlan,
        excludeUuids: Set<String>,
        failedDeletes: List<SyncMediaEntry>
    ) {
        // rebuild local after downloads
        val local = snapshotBuilder.build()
        // merge map: start remote-equivalent from local truth + keep conflict locals as-is
        val merged = linkedMapOf<String, SyncMediaEntry>()
        merged.putAll(local.media)
        // ensure uploaded entries present
        for (e in plan.toUpload) merged[e.uuid] = local.media[e.uuid] ?: e
        for (e in plan.metaLocalWins) merged[e.uuid] = local.media[e.uuid] ?: e
        // 上传失败的条目不得进入索引：索引声称存在而网盘无文件，他端下载必 404
        merged.keys.removeAll(excludeUuids)
        // 远端删除失败的条目保留在索引中：网盘文件仍在，索引若缺失会导致墓碑被误清、删除永不重试
        for (e in failedDeletes) merged.putIfAbsent(e.uuid, e)

        val index = SyncMediaIndex(SYNC_FORMAT_VERSION, merged.values.sortedByDescending { it.takenAt })
        val baby = plan.babyToUpload ?: local.baby
        val deviceId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
        val manifest = SyncManifest(
            formatVersion = SYNC_FORMAT_VERSION,
            exportedAt = System.currentTimeMillis(),
            deviceId = deviceId,
            mediaCount = index.items.size,
            contentHash = null,
            appVersion = BuildConfig.VERSION_NAME
        )
        pan.uploadText("$REMOTE_LATEST/media_index.json", SyncPackageCodec.encodeMediaIndex(index))
        if (baby != null) {
            pan.uploadText("$REMOTE_LATEST/baby.json", SyncPackageCodec.encodeBaby(baby))
        }
        pan.uploadText("$REMOTE_LATEST/manifest.json", SyncPackageCodec.encodeManifest(manifest))
    }

    private fun resolveLocalFile(uriString: String): File? {
        return try {
            MediaFileHelper.resolveFile(context, Uri.parse(uriString))
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        /** 墓碑保留期：过期后仍需确认远端无该条目才可清理，避免超期未同步导致删后复活。 */
        const val TOMBSTONE_TTL_MS = 30L * 24 * 3600 * 1000
    }
}
