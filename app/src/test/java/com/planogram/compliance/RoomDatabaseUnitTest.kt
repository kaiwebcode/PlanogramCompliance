package com.planogram.compliance

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RoomDatabaseUnitTest {

    @Test
    fun testJsonDatasetIntegrity() {
        val assetFile = File("src/main/assets/data/S507_Team_2_Display_SKU.json")
        assertTrue("JSON dataset asset file must exist", assetFile.exists())

        val jsonString = assetFile.readText(Charsets.UTF_8)
        val jsonArray = JSONArray(jsonString)

        assertEquals("Total display objects in JSON must be 114", 114, jsonArray.length())

        var totalSkus = 0
        var acg972SkuCount = 0

        for (i in 0 until jsonArray.length()) {
            val obj = jsonArray.getJSONObject(i)
            val displayId = obj.optString("DisplayID")
            val skuArray = obj.optJSONArray("SKU_Level")

            if (skuArray != null) {
                totalSkus += skuArray.length()
                if (displayId == "ACG972") {
                    acg972SkuCount = skuArray.length()
                }
            }
        }

        assertEquals("Total SKU records across all displays must be 2323", 2323, totalSkus)
        assertTrue("ACG972 must have associated SKU records", acg972SkuCount > 0)
    }
}
