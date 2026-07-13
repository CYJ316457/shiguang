package com.shiguang.baby.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "baby_info",
    indices = [Index(value = ["uuid"], unique = true)]
)
data class BabyInfoEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    @ColumnInfo(name = "uuid")
    val uuid: String,

    @ColumnInfo(name = "name")
    val name: String = "我的宝宝",

    @ColumnInfo(name = "birth_date")
    val birthDate: Long,

    @ColumnInfo(name = "avatar_uri")
    val avatarUri: String? = null,

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun toDomain() = com.shiguang.baby.domain.model.BabyInfo(
        id = id,
        uuid = uuid,
        name = name,
        birthDate = birthDate,
        avatarUri = avatarUri,
        createdAt = createdAt,
        updatedAt = updatedAt
    )

    companion object {
        fun fromDomain(domain: com.shiguang.baby.domain.model.BabyInfo) = BabyInfoEntity(
            id = domain.id,
            uuid = domain.uuid,
            name = domain.name,
            birthDate = domain.birthDate,
            avatarUri = domain.avatarUri,
            createdAt = domain.createdAt,
            updatedAt = domain.updatedAt
        )
    }
}
