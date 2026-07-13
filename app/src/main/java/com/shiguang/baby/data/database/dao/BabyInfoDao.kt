package com.shiguang.baby.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.shiguang.baby.data.database.entity.BabyInfoEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BabyInfoDao {

    @Query("SELECT * FROM baby_info LIMIT 1")
    fun getBabyInfo(): Flow<BabyInfoEntity?>

    @Query("SELECT * FROM baby_info LIMIT 1")
    suspend fun getBabyInfoOnce(): BabyInfoEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdate(babyInfo: BabyInfoEntity)

    @Query("DELETE FROM baby_info")
    suspend fun deleteAll()
}