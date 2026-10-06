package com.shiguang.baby.data.p2p

import android.content.Context
import android.net.Uri
import com.shiguang.baby.data.repository.BabyRepository
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.data.repository.MediaRepository
import com.shiguang.baby.data.sync.DeleteLogStore
import com.shiguang.baby.data.sync.LocalSnapshotBuilder
import com.shiguang.baby.domain.model.BabyInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.p2p.AVATAR_UUID
import com.shiguang.baby.domain.p2p.AvatarMeta
import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncMediaEntry
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

/** P2P 引擎对本机数据的全部依赖（引擎依赖此接口而非 Room/Context，便于 JVM 测试）。 */
interface P2pLocalStore {
    suspend fun buildSnapshot(): LocalSyncSnapshot
    suspend fun dirtyUuids(): Set<String>
    suspend fun deleteLog(): Map<String, Long>
    /** 返回该 uuid 对应的本地媒体文件（uuid 为头像标识时返回头像文件）；仅当文件可读（存在）时返回非 null。 */
    suspend fun mediaFile(uuid: String): File?
    /** 将校验通过的临时文件落为正式媒体并入库；若该 uuid 在删除日志中则同时清除（恢复语义）。
     *  落地为同目录临时文件 + 原子重命名替换，失败抛异常。 */
    suspend fun applyMedia(entry: SyncMediaEntry, downloadedFile: File)
    /** 仅应用元数据（备注等 LWW 胜出），不移动文件。条目不存在时忽略。 */
    suspend fun applyMeta(entry: SyncMediaEntry)
    /** 标记条目已成功发布到对方（清除 syncDirty）。 */
    suspend fun markSynced(uuids: Collection<String>)
    suspend fun deleteLocal(uuids: Collection<String>)
    suspend fun avatarMeta(): AvatarMeta?
    suspend fun avatarFile(): File?
    suspend fun applyAvatar(fromFile: File, meta: AvatarMeta)
    suspend fun applyBaby(baby: SyncBaby)
    fun freeBytes(): Long
}

class AndroidP2pLocalStore(
    private val context: Context,
    private val mediaRepository: MediaRepository,
    private val babyRepository: BabyRepository,
    private val deleteLogStore: DeleteLogStore
) : P2pLocalStore {

    private val snapshotBuilder = LocalSnapshotBuilder(context, mediaRepository, babyRepository)

    override suspend fun buildSnapshot(): LocalSyncSnapshot = snapshotBuilder.build()

    override suspend fun dirtyUuids(): Set<String> =
        mediaRepository.getAllMediaItemsOnce().filter { it.syncDirty }.map { it.uuid }.toSet()

    override suspend fun deleteLog(): Map<String, Long> = deleteLogStore.all()

    override suspend fun mediaFile(uuid: String): File? {
        if (uuid == AVATAR_UUID) return avatarFile()
        val item = mediaRepository.getByUuid(uuid) ?: return null
        return try {
            MediaFileHelper.resolveFile(context, Uri.parse(item.uri))?.takeIf { it.exists() }
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun applyMedia(entry: SyncMediaEntry, downloadedFile: File) {
        val extFromName = entry.file.substringAfterLast('.', "")
        val extension = if (extFromName.isNotBlank()) ".$extFromName" else MediaFileHelper.getExtension(entry.mimeType)
        val mediaType = entry.mediaTypeEnum()
        val subDir = when (mediaType) {
            MediaType.VIDEO -> "Movies"
            MediaType.AUDIO -> "Music"
            MediaType.PHOTO -> "Pictures"
        }
        val dir = File(context.filesDir, subDir)
        if (!dir.exists()) dir.mkdirs()
        // 原子落地：先就位同目录临时文件，再 renameTo 原子替换（参照 DeleteLogStore.mutate 模式）
        val dest = File(dir, "SYNC_${entry.uuid}$extension")
        val tmp = File(dir, "SYNC_${entry.uuid}.tmp")
        if (tmp.exists()) tmp.delete()
        if (!downloadedFile.renameTo(tmp) && !downloadedFile.copyTo(tmp, overwrite = true).exists()) {
            throw IOException("落地失败: ${entry.uuid}")
        }
        if (!tmp.renameTo(dest)) {
            // 目标已存在时部分平台 rename 失败：删除旧目标后重试一次
            dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.delete()
                throw IOException("落地失败: ${entry.uuid}")
            }
        }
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
            motionVideoOffset = entry.motionVideoOffset,
            motionVideoLength = entry.motionVideoLength,
            syncDirty = false
        )
        if (existing != null && existing.uri != uri) {
            MediaFileHelper.deleteInternalUri(context, existing.uri)
        }
        mediaRepository.upsertFromSync(item)
        deleteLogStore.clear(listOf(entry.uuid))
    }

    override suspend fun applyMeta(entry: SyncMediaEntry) {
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

    override suspend fun markSynced(uuids: Collection<String>) {
        uuids.forEach { mediaRepository.clearDirty(it) }
    }

    override suspend fun deleteLocal(uuids: Collection<String>) {
        mediaRepository.deleteByUuids(uuids)
    }

    override suspend fun avatarMeta(): AvatarMeta? {
        val baby = babyRepository.getBabyInfoOnce() ?: return null
        val uriString = baby.avatarUri ?: return null
        val file = try {
            MediaFileHelper.resolveFile(context, Uri.parse(uriString))
        } catch (_: Exception) {
            null
        } ?: return null
        if (!file.exists()) return null
        val ext = "." + file.extension.ifBlank { "jpg" }
        return AvatarMeta(
            contentHash = md5Hex(file),
            extension = ext,
            updatedAt = baby.updatedAt,
            fileName = "SYNC_$AVATAR_UUID$ext"
        )
    }

    override suspend fun avatarFile(): File? = try {
        val baby = babyRepository.getBabyInfoOnce() ?: return null
        val uriString = baby.avatarUri ?: return null
        MediaFileHelper.resolveFile(context, Uri.parse(uriString))?.takeIf { it.exists() }
    } catch (_: Exception) {
        null
    }

    override suspend fun applyAvatar(fromFile: File, meta: AvatarMeta) {
        val dir = File(context.filesDir, "Pictures")
        if (!dir.exists()) dir.mkdirs()
        // 不信任线上 fileName：文件名本地派生，扩展名过滤非法字符
        val safeExt = meta.extension.filter { it.isLetterOrDigit() }.ifBlank { "jpg" }
        val dest = File(dir, "SYNC_$AVATAR_UUID.$safeExt")
        if (dest.exists()) dest.delete()
        if (!fromFile.renameTo(dest) && !fromFile.copyTo(dest, overwrite = true).exists()) {
            throw IOException("头像落地失败")
        }
        val uri = MediaFileHelper.toFileProviderUri(context, dest).toString()
        val existing = babyRepository.getBabyInfoOnce()
        babyRepository.upsertFromSync(
            BabyInfo(
                id = existing?.id ?: 0,
                uuid = existing?.uuid ?: UUID.randomUUID().toString(),
                name = existing?.name ?: "我的宝宝",
                birthDate = existing?.birthDate ?: 0L,
                avatarUri = uri,
                createdAt = existing?.createdAt ?: meta.updatedAt,
                updatedAt = meta.updatedAt
            )
        )
    }

    override suspend fun applyBaby(baby: SyncBaby) {
        val existing = babyRepository.getBabyInfoOnce()
        babyRepository.upsertFromSync(
            BabyInfo(
                id = existing?.id ?: 0,
                uuid = baby.uuid,
                name = baby.name,
                birthDate = baby.birthDate,
                avatarUri = existing?.avatarUri,
                createdAt = baby.createdAt,
                updatedAt = baby.updatedAt
            )
        )
    }

    override fun freeBytes(): Long = context.filesDir.usableSpace

    private fun md5Hex(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        FileInputStream(file).use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
