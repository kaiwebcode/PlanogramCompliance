package com.planogram.compliance

import com.planogram.compliance.analysis.OfflineAnalysis
import com.planogram.compliance.analysis.parseCatalog
import org.junit.Assert.assertEquals
import org.junit.Test

class PlanogramInspectorTest {
    @Test
    fun testCatalogParsing() {
        val sampleJson = """{"products":[{"sku":"TEST-SKU","name":"Test Product","visualNotes":"Test Notes"}]}"""
        val catalog = parseCatalog(sampleJson)
        assertEquals(1, catalog.size)
        assertEquals("TEST-SKU", catalog[0].id)
    }
}
