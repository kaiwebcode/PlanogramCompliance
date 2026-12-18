package com.planogram.compliance.data.room

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

object JsonDatabaseSeeder {
    private const val TAG = "JsonDatabaseSeeder"

    suspend fun seedFromJsonIfNeeded(context: Context, database: AppDatabase) {
        withContext(Dispatchers.IO) {
            try {
                val displayCount = database.displayDao().getDisplayCount()
                val skuCount = database.skuDao().getSkuCount()
                if (displayCount > 0 && skuCount > 0) {
                    Log.d(TAG, "Database already seeded: displays=$displayCount, skus=$skuCount")
                    return@withContext
                }

                Log.d(TAG, "Seeding database from S507_Team_2_Display_SKU.json...")
                val jsonString = context.assets.open("data/S507_Team_2_Display_SKU.json").use {
                    it.bufferedReader().readText()
                }

                val jsonArray = JSONArray(jsonString)
                val displays = mutableListOf<DisplayEntity>()
                val allSkus = mutableListOf<SkuEntity>()

                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val store = obj.optString("Store", "S507")
                    val displayId = obj.optString("DisplayID", "")
                    if (displayId.isEmpty()) continue

                    val display = DisplayEntity(
                        store = store,
                        column1 = obj.optString("Column1").takeIf { !obj.isNull("Column1") },
                        team = obj.optString("Team").takeIf { !obj.isNull("Team") },
                        merchandiser = obj.optString("Merchandiser").takeIf { !obj.isNull("Merchandiser") },
                        displayId = displayId,
                        completion = if (!obj.isNull("Completion")) obj.optInt("Completion") else null,
                        planogram = obj.optString("Planogram").takeIf { !obj.isNull("Planogram") },
                        afterImagePath = obj.optString("AfterImagePath").takeIf { !obj.isNull("AfterImagePath") },
                        afterImageTime = obj.optString("AfterImageTime").takeIf { !obj.isNull("AfterImageTime") }
                    )
                    displays.add(display)

                    val skuArray = obj.optJSONArray("SKU_Level")
                    if (skuArray != null) {
                        for (j in 0 until skuArray.length()) {
                            val skuObj = skuArray.getJSONObject(j)
                            val skuEntity = SkuEntity(
                                store = store,
                                merchandiser = skuObj.optString("Merchandiser").takeIf { !skuObj.isNull("Merchandiser") },
                                displayId = displayId,
                                completion = if (!skuObj.isNull("Completion")) skuObj.optInt("Completion") else null,
                                category3 = skuObj.optString("Category3").takeIf { !skuObj.isNull("Category3") },
                                articleNo = skuObj.optString("ArticleNo").takeIf { !skuObj.isNull("ArticleNo") },
                                sku = skuObj.optString("SKU").takeIf { !skuObj.isNull("SKU") },
                                skuImage = skuObj.optString("SKUImage").takeIf { !skuObj.isNull("SKUImage") }
                            )
                            allSkus.add(skuEntity)
                        }
                    }
                }

                database.withTransaction {
                    database.displayDao().insertDisplays(displays)
                    database.skuDao().insertSkus(allSkus)
                }

                Log.d(TAG, "Successfully seeded database: displays=${displays.size}, skus=${allSkus.size}")
            } catch (e: Exception) {
                Log.e(TAG, "Error seeding database", e)
            }
        }
    }
}
