package com.shiguang.baby.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.shiguang.baby.data.database.dao.BabyInfoDao
import com.shiguang.baby.data.database.dao.MediaItemDao
import com.shiguang.baby.data.database.entity.BabyInfoEntity
import com.shiguang.baby.data.database.entity.MediaItemEntity
import java.util.UUID

@Database(
    entities = [BabyInfoEntity::class, MediaItemEntity::class],
    version = 7,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun babyInfoDao(): BabyInfoDao
    abstract fun mediaItemDao(): MediaItemDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE media_items ADD COLUMN note TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE media_items ADD COLUMN time_source TEXT NOT NULL DEFAULT 'NOW'"
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS media_items_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        uuid TEXT NOT NULL,
                        uri TEXT NOT NULL,
                        media_type TEXT NOT NULL,
                        taken_at INTEGER NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        mime_type TEXT NOT NULL,
                        file_size INTEGER NOT NULL,
                        duration_ms INTEGER,
                        thumbnail_uri TEXT,
                        baby_id INTEGER NOT NULL,
                        note TEXT NOT NULL,
                        time_source TEXT NOT NULL,
                        content_hash TEXT,
                        remote_fs_id TEXT,
                        sync_dirty INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO media_items_new (
                        id, uuid, uri, media_type, taken_at, created_at, updated_at,
                        mime_type, file_size, duration_ms, thumbnail_uri, baby_id,
                        note, time_source, content_hash, remote_fs_id, sync_dirty
                    )
                    SELECT
                        id,
                        lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' ||
                            substr(hex(randomblob(2)),2) || '-' ||
                            substr('89ab', abs(random()) % 4 + 1, 1) ||
                            substr(hex(randomblob(2)),2) || '-' || hex(randomblob(6))),
                        uri,
                        media_type,
                        taken_at,
                        created_at,
                        created_at,
                        mime_type,
                        file_size,
                        duration_ms,
                        thumbnail_uri,
                        baby_id,
                        note,
                        time_source,
                        NULL,
                        NULL,
                        1
                    FROM media_items
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE media_items")
                db.execSQL("ALTER TABLE media_items_new RENAME TO media_items")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_media_items_uuid ON media_items(uuid)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS baby_info_new (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        uuid TEXT NOT NULL,
                        name TEXT NOT NULL,
                        birth_date INTEGER NOT NULL,
                        avatar_uri TEXT,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO baby_info_new (
                        id, uuid, name, birth_date, avatar_uri, created_at, updated_at
                    )
                    SELECT
                        id,
                        lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' ||
                            substr(hex(randomblob(2)),2) || '-' ||
                            substr('89ab', abs(random()) % 4 + 1, 1) ||
                            substr(hex(randomblob(2)),2) || '-' || hex(randomblob(6))),
                        name,
                        birth_date,
                        avatar_uri,
                        created_at,
                        updated_at
                    FROM baby_info
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE baby_info")
                db.execSQL("ALTER TABLE baby_info_new RENAME TO baby_info")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_baby_info_uuid ON baby_info(uuid)"
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_media_items_taken_at ON media_items(taken_at)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_media_items_media_type_taken_at ON media_items(media_type, taken_at)"
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_media_items_content_hash ON media_items(content_hash)"
                )
            }
        }

        // 动态照片/实况照片：记录内嵌短视频在主文件中的字节区间（null=普通照片）
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE media_items ADD COLUMN motion_video_offset INTEGER"
                )
                db.execSQL(
                    "ALTER TABLE media_items ADD COLUMN motion_video_length INTEGER"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "shiguang.db"
                )
                    .addMigrations(
                        MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                        MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }

        fun newUuid(): String = UUID.randomUUID().toString()
    }
}
