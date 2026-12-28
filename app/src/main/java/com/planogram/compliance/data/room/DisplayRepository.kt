package com.planogram.compliance.data.room

import kotlinx.coroutines.flow.Flow

class DisplayRepository(private val displayDao: DisplayDao, private val skuDao: SkuDao) {
    val allDisplays: Flow<List<DisplayEntity>> = displayDao.getAllDisplays()

    suspend fun getDisplayCount(): Int = displayDao.getDisplayCount()
    suspend fun getSkuCount(): Int = skuDao.getSkuCount()
    suspend fun getAllDisplaysList(): List<DisplayEntity> = displayDao.getAllDisplaysList()

    suspend fun getDisplayWithSkus(displayId: String, store: String): DisplayWithSkus? {
        return displayDao.getDisplayWithSkus(displayId, store)
    }

    fun getSkusForDisplay(displayId: String, store: String): Flow<List<SkuEntity>> {
        return skuDao.getSkusForDisplay(displayId, store)
    }
}
