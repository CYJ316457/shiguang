package com.shiguang.baby.data.repository

import android.content.Context
import android.net.Uri
import com.shiguang.baby.data.database.dao.MediaItemDao
import com.shiguang.baby.data.database.entity.HomeMediaItemRow
import com.shiguang.baby.data.database.entity.MediaItemEntity
import com.shiguang.baby.data.sync.DeleteLogStore
import com.shiguang.baby.domain.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.util.UUID

class MediaRepository(
    private val mediaItemDao: MediaItemDao,
    private val appContext: Context,
    private val onDataChanged: () -> Unit = {},
    private val deleteLog: DeleteLogStore? = null
) {

    fun getAllMediaItems(): Flow<List<MediaItem>> {
        return mediaItemDao.getAllMediaItems().map { entities ->
            entities.map { it.toDomain() }
        }
    }

    fun getHomeMediaItems(): Flow<List<MediaItem>> =
        mediaItemDao.getHomeMediaItems()
            .map { rows -> rows.map(HomeMediaItemRow::toDomain) }
            .flowOn(Dispatchers.Default)

    suspend fun getAllMediaItemsOnce(): List<MediaItem> {
        return mediaItemDao.getAllMediaItemsOnce().map { it.toDomain() }
    }

    suspend fun getLatestMediaItemOnce(): MediaItem? {
        return mediaItemDao.getLatestMediaItemOnce()?.toDomain()
    }

    suspend fun getLatestVisualMediaItemOnce(): MediaItem? {
        return mediaItemDao.getLatestVisualMediaItemOnce()?.toDomain()
    }

    suspend fun getRecentVisualMediaOnce(limit: Int): List<MediaItem> {
        return mediaItemDao.getRecentVisualMediaOnce(limit).map { it.toDomain() }
    }

    suspend fun getById(id: Long): MediaItem? {
        return mediaItemDao.getById(id)?.toDomain()
    }

    suspend fun getByUuid(uuid: String): MediaItem? {
        return mediaItemDao.getByUuid(uuid)?.toDomain()
    }

    suspend fun findByContentHash(hash: String): MediaItem? {
        return mediaItemDao.getByContentHash(hash)?.toDomain()
    }

    suspend fun getDirty(): List<MediaItem> {
        return mediaItemDao.getDirty().map { it.toDomain() }
    }

    suspend fun insert(mediaItem: MediaItem): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val withIdentity = mediaItem.copy(
            uuid = mediaItem.uuid.ifBlank { UUID.randomUUID().toString() },
            createdAt = if (mediaItem.createdAt > 0) mediaItem.createdAt else now,
            updatedAt = if (mediaItem.updatedAt > 0) mediaItem.updatedAt else now,
            syncDirty = true,
            contentHash = mediaItem.contentHash ?: computeContentHash(mediaItem.uri)
        )
        if (mediaItemDao.getByUuid(withIdentity.uuid) != null) {
            throw IllegalArgumentException("媒体 uuid 已存在：${withIdentity.uuid}")
        }
        mediaItemDao.insert(MediaItemEntity.fromDomain(withIdentity)).also {
            onDataChanged()
        }
    }

    suspend fun insertAll(mediaItems: List<MediaItem>): List<Long> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val inserted = mediaItemDao.insertAll(
            mediaItems.map { item ->
                val withIdentity = item.copy(
                    uuid = item.uuid.ifBlank { UUID.randomUUID().toString() },
                    createdAt = if (item.createdAt > 0) item.createdAt else now,
                    updatedAt = if (item.updatedAt > 0) item.updatedAt else now,
                    syncDirty = true,
                    contentHash = item.contentHash ?: computeContentHash(item.uri)
                )
                MediaItemEntity.fromDomain(withIdentity)
            }
        )
        if (mediaItems.isNotEmpty()) {
            onDataChanged()
        }
        inserted
    }

    suspend fun update(mediaItem: MediaItem) {
        val old = mediaItemDao.getById(mediaItem.id)?.toDomain()
        val now = System.currentTimeMillis()
        val uriChanged = old != null && old.uri != mediaItem.uri
        val hash = when {
            !mediaItem.contentHash.isNullOrBlank() && !uriChanged -> mediaItem.contentHash
            else -> computeContentHash(mediaItem.uri)
        }
        val updated = mediaItem.copy(
            uuid = mediaItem.uuid.ifBlank { old?.uuid ?: UUID.randomUUID().toString() },
            updatedAt = now,
            contentHash = hash,
            syncDirty = true
        )
        mediaItemDao.update(MediaItemEntity.fromDomain(updated))
        if (old != null && old.uri != mediaItem.uri) {
            MediaFileHelper.deleteInternalUri(appContext, old.uri)
        }
        if (old != null && old.thumbnailUri != null && old.thumbnailUri != mediaItem.thumbnailUri) {
            MediaFileHelper.deleteInternalUri(appContext, old.thumbnailUri)
        }
        onDataChanged()
    }

    suspend fun upsertFromSync(mediaItem: MediaItem) {
        val existing = mediaItemDao.getByUuid(mediaItem.uuid)
        if (existing == null) {
            mediaItemDao.insert(
                MediaItemEntity.fromDomain(
                    mediaItem.copy(
                        id = 0,
                        uuid = mediaItem.uuid.ifBlank { UUID.randomUUID().toString() }
                    )
                )
            )
        } else {
            mediaItemDao.update(
                MediaItemEntity.fromDomain(
                    mediaItem.copy(id = existing.id, uuid = existing.uuid)
                )
            )
        }
        onDataChanged()
    }

    suspend fun updateSyncMeta(
        uuid: String,
        contentHash: String?,
        remoteFsId: String?,
        syncDirty: Boolean,
        updatedAt: Long = System.currentTimeMillis()
    ) {
        mediaItemDao.updateSyncMeta(uuid, contentHash, remoteFsId, syncDirty, updatedAt)
    }

    suspend fun clearDirty(uuid: String) {
        mediaItemDao.clearDirty(uuid)
    }

    /** 回写动态照片内嵌视频区间；派生数据，不改 updated_at/sync_dirty。 */
    suspend fun updateMotionOffset(id: Long, offset: Long, length: Long?) {
        mediaItemDao.updateMotionOffset(id, offset, length)
        onDataChanged()
    }

    suspend fun deleteById(id: Long) {
        val old = mediaItemDao.getById(id)?.toDomain()
        mediaItemDao.deleteById(id)
        if (old != null) {
            deleteLog?.record(listOf(old.uuid))
            MediaFileHelper.deleteInternalUri(appContext, old.uri)
            MediaFileHelper.deleteInternalUri(appContext, old.thumbnailUri)
        }
        onDataChanged()
    }

    suspend fun deleteByIds(ids: List<Long>) {
        if (ids.isEmpty()) return
        val files = ids.mapNotNull { id -> mediaItemDao.getById(id)?.toDomain() }
        mediaItemDao.deleteByIds(ids)
        if (files.isNotEmpty()) {
            deleteLog?.record(files.map { it.uuid })
        }
        files.forEach { old ->
            MediaFileHelper.deleteInternalUri(appContext, old.uri)
            MediaFileHelper.deleteInternalUri(appContext, old.thumbnailUri)
        }
        onDataChanged()
    }

    /** 按 uuid 删除（同步通道使用）；内部复用 deleteByIds，日志只记一次。 */
    suspend fun deleteByUuids(uuids: Collection<String>) {
        if (uuids.isEmpty()) return
        val ids = uuids.mapNotNull { uuid -> mediaItemDao.getByUuid(uuid)?.id }
        deleteByIds(ids)
    }

    fun computeContentHash(uriString: String): String? {
        return try {
            val uri = Uri.parse(uriString)
            val file = MediaFileHelper.resolveFile(appContext, uri)
            if (file != null && file.exists()) {
                hashStream(file.inputStream())
            } else {
                appContext.contentResolver.openInputStream(uri)?.use { hashStream(it) }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun hashStream(input: java.io.InputStream): String {
        val digest = MessageDigest.getInstance("MD5")
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            digest.update(buf, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun ensureContentHashes() {
        val all = mediaItemDao.getAllMediaItemsOnce()
        for (entity in all) {
            if (!entity.contentHash.isNullOrBlank()) continue
            val hash = computeContentHash(entity.uri) ?: continue
            mediaItemDao.update(entity.copy(contentHash = hash))
        }
    }
}
