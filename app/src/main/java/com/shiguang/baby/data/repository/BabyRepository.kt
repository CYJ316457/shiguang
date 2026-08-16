package com.shiguang.baby.data.repository

import com.shiguang.baby.data.database.dao.BabyInfoDao
import com.shiguang.baby.data.database.entity.BabyInfoEntity
import com.shiguang.baby.domain.model.BabyInfo
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

class BabyRepository(
    private val babyInfoDao: BabyInfoDao,
    private val onDataChanged: () -> Unit = {}
) {

    fun getBabyInfo(): Flow<BabyInfo?> {
        return babyInfoDao.getBabyInfo().map { entity -> entity?.toDomain() }
    }

    suspend fun getBabyInfoOnce(): BabyInfo? {
        return babyInfoDao.getBabyInfoOnce()?.toDomain()
    }

    suspend fun saveBabyInfo(babyInfo: BabyInfo) {
        val existing = babyInfoDao.getBabyInfoOnce()
        val now = System.currentTimeMillis()
        val toSave = babyInfo.copy(
            id = if (babyInfo.id != 0L) babyInfo.id else (existing?.id ?: 0L),
            uuid = when {
                babyInfo.uuid.isNotBlank() -> babyInfo.uuid
                !existing?.uuid.isNullOrBlank() -> existing!!.uuid
                else -> UUID.randomUUID().toString()
            },
            createdAt = if (existing != null) existing.createdAt else {
                if (babyInfo.createdAt > 0) babyInfo.createdAt else now
            },
            updatedAt = now
        )
        babyInfoDao.insertOrUpdate(BabyInfoEntity.fromDomain(toSave))
        onDataChanged()
    }

    suspend fun upsertFromSync(babyInfo: BabyInfo) {
        val existing = babyInfoDao.getBabyInfoOnce()
        val toSave = babyInfo.copy(
            id = existing?.id ?: 0L,
            uuid = babyInfo.uuid.ifBlank {
                existing?.uuid ?: UUID.randomUUID().toString()
            },
            createdAt = existing?.createdAt ?: babyInfo.createdAt,
            updatedAt = babyInfo.updatedAt
        )
        babyInfoDao.insertOrUpdate(BabyInfoEntity.fromDomain(toSave))
        onDataChanged()
    }
}
