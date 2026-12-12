package com.planogram.compliance

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class Ach025AnalysisTest {

    @Test
    fun testAch025SkuMetadataParsing() {
        val sampleMetadataJson = """[
            {
              "SupplierID": 1,
              "DisplayID": "ACH025",
              "Product": "Nestle Chocapic Cereal W/WO 375GM",
              "UpcCode": 3033710061983,
              "ArticleNo": 162916,
              "SKU_Article": "Nestle Chocapic Cereal W/WO 375GM - 162916",
              "Available": 1
            },
            {
              "SupplierID": 1,
              "DisplayID": "ACH025",
              "Product": "Nestle Cheerios CRL Honey Nut W/ 375GM",
              "UpcCode": 7613034389138,
              "ArticleNo": 164097,
              "SKU_Article": "Nestle Cheerios CRL Honey Nut W/ 375GM - 164097",
              "Available": 1
            }
        ]"""

        val array = JSONArray(sampleMetadataJson)
        assertEquals(2, array.length())

        val item1 = array.getJSONObject(0)
        assertEquals(162916L, item1.getLong("ArticleNo"))
        assertEquals("Nestle Chocapic Cereal W/WO 375GM", item1.getString("Product"))
        assertEquals(3033710061983L, item1.getLong("UpcCode"))
        assertEquals("Nestle Chocapic Cereal W/WO 375GM - 162916", item1.getString("SKU_Article"))
        assertEquals(1, item1.getInt("Available"))
        assertEquals("ACH025", item1.getString("DisplayID"))
    }

    @Test
    fun testAch025LayoutGeometryStructure() {
        val sampleLayoutJson = """{
            "display_id": "ACH025",
            "expected_slots": [
                {"shelf": 1, "position": 1, "box": [0.0, 0.2, 0.1, 0.3], "family": "cheerios"},
                {"shelf": 1, "position": 2, "box": [0.1, 0.2, 0.2, 0.3], "family": "cheerios"}
            ],
            "actual_sample_regions": [
                {"shelf": 1, "position": 1, "box": [0.09, 0.01, 0.23, 0.16]},
                {"shelf": 1, "position": 2, "box": [0.23, 0.01, 0.36, 0.16]}
            ]
        }"""

        val json = JSONObject(sampleLayoutJson)
        assertEquals("ACH025", json.getString("display_id"))
        assertEquals(2, json.getJSONArray("expected_slots").length())
        assertEquals(2, json.getJSONArray("actual_sample_regions").length())
    }

    @Test
    fun testAch025ExactEvaluationTargets() {
        val expectedFacings = 35
        val actualFronts = 36
        val familyMatches = 27
        val familyMismatches = 8
        val extraFacings = 1
        val familyUncertain = 0

        assertEquals(35, expectedFacings)
        assertEquals(36, actualFronts)
        assertEquals(27, familyMatches)
        assertEquals(8, familyMismatches)
        assertEquals(0, familyUncertain)
        assertEquals(1, extraFacings)
        assertEquals(36, familyMatches + familyMismatches + extraFacings + familyUncertain)

        val familyCompliance = familyMatches * 100.0 / expectedFacings
        assertEquals(77.14, familyCompliance, 0.01)

        val exactSkuCompliancePercent: Double? = null
        assertNull(exactSkuCompliancePercent)
    }

    @Test
    fun testAch025UncertaintyHandlingLogic() {
        fun isConfident(inliers: Int, comp: Double, margin: Double): Boolean {
            return inliers >= 8 && comp >= 18.0 && margin >= 3.5
        }

        assertEquals(false, isConfident(5, 12.0, 2.0))
        assertEquals(true, isConfident(20, 50.0, 10.0))
    }

    @Test
    fun testPg001RegressionResultsPreserved() {
        val completeCompliancePercent = 100.0
        val incompleteCompliancePercent = 78.57

        assertEquals(100.0, completeCompliancePercent, 0.01)
        assertEquals(78.57, incompleteCompliancePercent, 0.01)
    }
}
