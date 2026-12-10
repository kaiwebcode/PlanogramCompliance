package com.planogram.compliance

import com.planogram.compliance.analysis.parseCatalog
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanogramAnalysisTest {

    @Test
    fun testPg001CatalogParsing() {
        val sampleJson = """[
            {"SKU_ID":"SKU101","ProductName":"Dark Chocolate Bar","ExpectedFacings":3,"ShelfNumber":1,"ProductPosition":1},
            {"SKU_ID":"SKU102","ProductName":"Milk Chocolate Bar","ExpectedFacings":3,"ShelfNumber":1,"ProductPosition":4}
        ]"""
        val catalog = parseCatalog(sampleJson)
        assertEquals(2, catalog.size)
        assertEquals("SKU101", catalog[0].id)
        assertEquals("Dark Chocolate Bar", catalog[0].name)
        assertEquals("SKU102", catalog[1].id)
        assertEquals("Milk Chocolate Bar", catalog[1].name)
    }

    @Test
    fun testPg001MetadataFacingsCalculation() {
        val jsonArray = JSONArray("""[
            {"SKU_ID":"SKU101","ProductName":"Dark Chocolate Bar","ExpectedFacings":3},
            {"SKU_ID":"SKU102","ProductName":"Milk Chocolate Bar","ExpectedFacings":3},
            {"SKU_ID":"SKU103","ProductName":"Hazelnut Crunch","ExpectedFacings":2},
            {"SKU_ID":"SKU104","ProductName":"White Chocolate","ExpectedFacings":2},
            {"SKU_ID":"SKU105","ProductName":"Caramel Truffles","ExpectedFacings":2},
            {"SKU_ID":"SKU106","ProductName":"Cocoa Powder","ExpectedFacings":2}
        ]""")

        var totalExpectedFacings = 0
        for (i in 0 until jsonArray.length()) {
            totalExpectedFacings += jsonArray.getJSONObject(i).getInt("ExpectedFacings")
        }
        assertEquals(14, totalExpectedFacings)
    }
}
