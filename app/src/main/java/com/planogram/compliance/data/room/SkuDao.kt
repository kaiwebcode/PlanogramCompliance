package com.planogram.compliance.data.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SkuDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSkus(skus: List<SkuEntity>)

    @Query("SELECT * FROM sku_level WHERE DisplayID = :displayId AND Store = :store")
    fun getSkusForDisplay(displayId: String, store: String): Flow<List<SkuEntity>>

    @Query("SELECT * FROM sku_level WHERE DisplayID = :displayId AND Store = :store")
    suspend fun getSkusForDisplayList(displayId: String, store: String): List<SkuEntity>

    @Query("SELECT COUNT(*) FROM sku_level")
    suspend fun getSkuCount(): Int
}
