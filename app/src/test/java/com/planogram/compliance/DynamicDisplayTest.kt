package com.planogram.compliance

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DynamicDisplayTest {

    @Test
    fun testDisplaysAcg972Acg973Acg975() {
        val assetFile = File("src/main/assets/data/S507_Team_2_Display_SKU.json")
        assertTrue("JSON dataset asset file must exist", assetFile.exists())

        val jsonString = assetFile.readText(Charsets.UTF_8)
        val jsonArray = JSONArray(jsonString)

        val targetDisplayIds = listOf("ACG972", "ACG973", "ACG975")
        val foundDisplays = mutableMapOf<String, JSONObjectData>()

        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.getJSONObject(i)
            val displayId = obj.optString("DisplayID")
            if (targetDisplayIds.contains(displayId)) {
                val store = obj.optString("Store", "S507")
                val pog = obj.optString("Planogram")
                val afterImg = obj.optString("AfterImagePath")
                val skus = obj.optJSONArray("SKU_Level")
                val skuCount = skus?.length() ?: 0

                foundDisplays[displayId] = JSONObjectData(store, pog, afterImg, skuCount)
            }
        }

        for (id in targetDisplayIds) {
            val data = foundDisplays[id]
            assertNotNull("Display $id must be present in JSON dataset", data)
            assertEquals("Store must be S507 for $id", "S507", data!!.store)
            assertTrue("Planogram URL must not be blank for $id", data.planogram.isNotBlank())
            assertTrue("AfterImagePath URL must not be blank for $id", data.afterImagePath.isNotBlank())
            assertTrue("SKU count must be > 0 for $id", data.skuCount > 0)
            println("Verified Display $id: Store=${data.store}, SKU count=${data.skuCount}, Planogram=${data.planogram}")
        }
    }

    private data class JSONObjectData(
        val store: String,
        val planogram: String,
        val afterImagePath: String,
        val skuCount: Int
    )
}
