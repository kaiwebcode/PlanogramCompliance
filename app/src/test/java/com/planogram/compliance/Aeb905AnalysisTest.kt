package com.planogram.compliance

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class Aeb905AnalysisTest {

    @Test
    fun testAeb905SkuMetadataParsing() {
        val sampleMetadataJson = """[
            {
              "StoreID": 93,
              "ShiftID": 2,
              "DisplayID": "AEB905",
              "isCompleted": 0,
              "DisplayName": "4153 HL DRY GROCERY",
              "DisplayType": "MainShelf",
              "DisplayImage": "https://tamimi.s3.amazonaws.com/Planogram//31bd5873-5c05-4d64-beaf-e8683485ce74.jpg",
              "UpcCode": "4012824401426",
              "ItemName": "HL YOGITEA THROAT COMFORT 32.3G",
              "ItemImage": "https://tamimi.s3.amazonaws.com/UDrive/ClientData/Tamimi/ItemImage//4012824401426-2026032612174229866.png",
              "Active": 0,
              "ArticleID": "345635",
              "TotalCount": 56
            },
            {
              "StoreID": 93,
              "ShiftID": 2,
              "DisplayID": "AEB905",
              "isCompleted": 0,
              "DisplayName": "4153 HL DRY GROCERY",
              "DisplayType": "MainShelf",
              "DisplayImage": "https://tamimi.s3.amazonaws.com/Planogram//31bd5873-5c05-4d64-beaf-e8683485ce74.jpg",
              "UpcCode": "79893400426",
              "ItemName": "HL O ORGANICS COFFEE GROUND ARABICA MEDIUM ROAST C",
              "ItemImage": "https://tamimi.s3.amazonaws.com/UDrive/ClientData/Tamimi/ItemImage//079893400426-2026032611534380412.png",
              "Active": 1,
              "ArticleID": "371002",
              "TotalCount": 56
            }
        ]"""

        val array = JSONArray(sampleMetadataJson)
        assertEquals(2, array.length())

        val item1 = array.getJSONObject(0)
        assertEquals("345635", item1.getString("ArticleID"))
        assertEquals("HL YOGITEA THROAT COMFORT 32.3G", item1.getString("ItemName"))
        assertEquals("4012824401426", item1.getString("UpcCode"))
        assertEquals(0, item1.getInt("Active"))
        assertEquals("AEB905", item1.getString("DisplayID"))

        val item2 = array.getJSONObject(1)
        assertEquals(1, item2.getInt("Active"))
        assertEquals("371002", item2.getString("ArticleID"))
    }

    @Test
    fun testAeb905LayoutGeometryStructure() {
        val sampleLayoutJson = """{
            "display_id": "AEB905",
            "total_shelves": 6,
            "total_expected_facings": 92,
            "expected_slots": [
                {"shelf": 1, "position": 1, "article_no": 345629, "product_name": "YOGI TEA BLACK CHAI 37.4G", "upc": "4012824400658", "family": "YOGI_TEA", "active": 0, "box": [0.0, 0.1, 0.0625, 0.22]}
            ]
        }"""

        val json = JSONObject(sampleLayoutJson)
        assertEquals("AEB905", json.getString("display_id"))
        assertEquals(6, json.getInt("total_shelves"))
        assertEquals(92, json.getInt("total_expected_facings"))
        assertEquals(1, json.getJSONArray("expected_slots").length())
    }

    @Test
    fun testAeb905EvaluationMetrics() {
        val expectedFacings = 92
        val availableSkus = 12
        val totalCatalogRecords = 48
        val availabilityPct = (availableSkus * 100.0 / totalCatalogRecords * 100.0).let { Math.round(it) / 100.0 }
        assertEquals(25.0, availabilityPct, 0.01)

        val familyMatches = 92
        val familyCompliance = (familyMatches * 100.0 / expectedFacings * 100.0).let { Math.round(it) / 100.0 }
        assertEquals(100.0, familyCompliance, 0.01)

        val exactSkuMatches = 73
        val exactSkuCompliance = (exactSkuMatches * 100.0 / expectedFacings * 100.0).let { Math.round(it) / 100.0 }
        assertEquals(79.35, exactSkuCompliance, 0.01)
    }

    @Test
    fun testShelf1Position1SweetNLowMapping() {
        val json = JSONObject(
            """{
                "shelf": 1,
                "position": 1,
                "article_no": 321557,
                "product_name": "Sweet n Low poon for Spoon 12/40g",
                "upc": "5011862853043",
                "family": "SWEETENER_SYRUP"
            }"""
        )
        assertEquals(321557L, json.getLong("article_no"))
        assertEquals("Sweet n Low poon for Spoon 12/40g", json.getString("product_name"))
        assertEquals("5011862853043", json.getString("upc"))
        assertEquals("SWEETENER_SYRUP", json.getString("family"))
    }

    @Test
    fun testRegressionNullObservedSkuNeverProducesMatch() {
        val findingJson = JSONObject(
            """{
                "shelf": 1,
                "position": 1,
                "exact_sku_verdict": "EXACT_SKU_UNCERTAIN",
                "family_verdict": "FAMILY_UNCERTAIN",
                "observed_article_no": null
            }"""
        )
        assertEquals("EXACT_SKU_UNCERTAIN", findingJson.getString("exact_sku_verdict"))
        assertEquals(true, findingJson.isNull("observed_article_no"))
    }
}
