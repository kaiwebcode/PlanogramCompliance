package com.planogram.compliance.data.room

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface DisplayDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertDisplays(displays: List<DisplayEntity>)

    @Query("SELECT * FROM display_level")
    fun getAllDisplays(): Flow<List<DisplayEntity>>

    @Query("SELECT * FROM display_level")
    suspend fun getAllDisplaysList(): List<DisplayEntity>

    @Query("SELECT * FROM display_level WHERE DisplayID = :displayId AND Store = :store LIMIT 1")
    suspend fun getDisplay(displayId: String, store: String): DisplayEntity?

    @Transaction
    @Query("SELECT * FROM display_level WHERE DisplayID = :displayId AND Store = :store LIMIT 1")
    suspend fun getDisplayWithSkus(displayId: String, store: String): DisplayWithSkus?

    @Query("SELECT COUNT(*) FROM display_level")
    suspend fun getDisplayCount(): Int
}
