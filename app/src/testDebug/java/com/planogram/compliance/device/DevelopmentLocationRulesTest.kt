package com.planogram.compliance.device

import org.junit.Assert.*
import org.junit.Test

class DevelopmentLocationRulesTest {
    @Test fun provisionalBoundariesRejectStaleOrInaccurateFixes() {
        val rules = DevelopmentLocationRules()
        assertNull(rules.problem(50f, 30_000))
        assertNotNull(rules.problem(51f, 30_000))
        assertNotNull(rules.problem(49f, 30_001))
        assertNotNull(rules.problem(Float.NaN, 0))
        assertTrue(rules.withinRadius(100f))
        assertFalse(rules.withinRadius(100.1f))
        assertEquals(30_000L, rules.timeoutMillis)
    }
}
