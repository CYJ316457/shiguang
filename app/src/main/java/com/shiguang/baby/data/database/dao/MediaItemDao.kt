package com.shiguang.baby.data.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.shiguang.baby.data.database.entity.HomeMediaItemRow
import com.shiguang.baby.data.database.entity.MediaItemEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MediaItemDao {

    @Query("SELECT * FROM media_items ORDER BY taken_at DESC, id DESC")
    fun getAllMediaItems(): Flow<List<MediaItemEntity>>

    @Query("SELECT * FROM media_items ORDER BY taken_at DESC, id DESC")
    suspend fun getAllMediaItemsOnce(): List<MediaItemEntity>

    @Query(
        """
        SELECT * FROM media_items
        ORDER BY taken_at DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun getLatestMediaItemOnce(): MediaItemEntity?

    @Query(
        """
        SELECT * FROM media_items
        WHERE media_type IN ('PHOTO', 'VIDEO')
        ORDER BY taken_at DESC, id DESC
        LIMIT 1
        """
    )
    suspend fun getLatestVisualMediaItemOnce(): MediaItemEntity?

    @Query(
        """
        SELECT * FROM media_items
        WHERE media_type IN ('PHOTO', 'VIDEO')
        ORDER BY taken_at DESC, id DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentVisualMediaOnce(limit: Int): List<MediaItemEntity>

    @Query(
        """
        SELECT id, uuid, uri, media_type, taken_at, mime_type, file_size,
               duration_ms, thumbnail_uri, baby_id, note, time_source,
               motion_video_offset, motion_video_length
        FROM media_items
        ORDER BY taken_at DESC, id DESC
        """
    )
    fun getHomeMediaItems(): Flow<List<HomeMediaItemRow>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(mediaItem: MediaItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(mediaItems: List<MediaItemEntity>): List<Long>

    @Update
    suspend fun update(mediaItem: MediaItemEntity)

    @Delete
    suspend fun delete(mediaItem: MediaItemEntity)

    @Query("DELETE FROM media_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM media_items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    @Query("SELECT * FROM media_items WHERE id = :id")
    suspend fun getById(id: Long): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE uuid = :uuid LIMIT 1")
    suspend fun getByUuid(uuid: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE content_hash = :hash LIMIT 1")
    suspend fun getByContentHash(hash: String): MediaItemEntity?

    @Query("SELECT * FROM media_items WHERE sync_dirty = 1")
    suspend fun getDirty(): List<MediaItemEntity>

    @Query(
        """
        UPDATE media_items SET
            content_hash = :contentHash,
            remote_fs_id = :remoteFsId,
            sync_dirty = :syncDirty,
            updated_at = :updatedAt
        WHERE uuid = :uuid
        """
    )
    suspend fun updateSyncMeta(
        uuid: String,
        contentHash: String?,
        remoteFsId: String?,
        syncDirty: Boolean,
        updatedAt: Long
    )

    @Query("UPDATE media_items SET sync_dirty = 0 WHERE uuid = :uuid")
    suspend fun clearDirty(uuid: String)

    /** 只回写动态照片内嵌视频区间（由文件内容派生，不触碰 updated_at/sync_dirty）。 */
    @Query(
        """
        UPDATE media_items SET
            motion_video_offset = :offset,
            motion_video_length = :length
        WHERE id = :id
        """
    )
    suspend fun updateMotionOffset(id: Long, offset: Long?, length: Long?)
}
