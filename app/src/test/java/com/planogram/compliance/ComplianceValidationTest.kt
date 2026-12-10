package com.planogram.compliance

import com.planogram.compliance.analysis.Verdict
import com.planogram.compliance.analysis.compareDisplays
import com.planogram.compliance.analysis.parseCatalog
import com.planogram.compliance.analysis.parseDisplay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4

@RunWith(JUnit4::class)
class ComplianceValidationTest {
    // Manually enumerated two-shelf layout used as a validation fixture.
    // These rows simulate the structured recognition boundary in unit tests.
    private val skuIds = setOf("OAT", "SOY", "TEA")
    private val approvedRows = listOf(
        slot(1, 1, "OAT", 2), slot(1, 2, "SOY", 1),
        slot(2, 1, "TEA", 1), slot(2, 2, "OAT", 1), slot(2, 3, null, 0, "EMPTY"),
    )
    private val approved = parseDisplay(display(approvedRows), skuIds)
    private val keys = approved.slots.map { it.position }.toSet()

    @Test fun compliantDisplayWithRepeatedSkuAndPlannedEmptyPosition() {
        val findings = compareDisplays(approved, actual(alignedRows()))
        assertEquals(List(5) { Verdict.MATCH }, findings.map { it.verdict })
        assertEquals(listOf(1, 1, 2, 2, 2), findings.map { it.expected?.position?.shelf })
    }

    @Test fun swappedPositionsAreBothMismatches() {
        val observed = alignedRows().toMutableList()
        observed[0] = actualSlot(1, 1, "SOY", 1)
        observed[1] = actualSlot(1, 2, "OAT", 2)
        assertEquals(
            listOf(Verdict.MISMATCH, Verdict.MISMATCH, Verdict.MATCH, Verdict.MATCH, Verdict.MATCH),
            compareDisplays(approved, actual(observed)).map { it.verdict },
        )
    }

    @Test fun missingProductRequiresExplicitVisibleEmptySlot() {
        val observed = alignedRows()
        val empty = observed.toMutableList().apply { set(2, actualSlot(2, 1, null, 0, "EMPTY")) }
        val missing = compareDisplays(approved, actual(empty))[2]
        assertEquals(Verdict.MISMATCH, missing.verdict)
        val unreported = compareDisplays(approved, actual(observed.filterIndexed { index, _ -> index != 2 }))[2]
        assertEquals(Verdict.UNCERTAIN, unreported.verdict)
        assertNull(unreported.observed)
    }

    @Test fun facingDiscrepancyAndUnreadableVariantRemainDistinct() {
        val observed = alignedRows().toMutableList()
        observed[0] = actualSlot(1, 1, "OAT", 1)
        observed[3] = actualSlot(2, 2, null, null, "UNKNOWN")
        val findings = compareDisplays(approved, actual(observed))
        assertEquals(Verdict.MISMATCH, findings[0].verdict)
        assertEquals(Verdict.UNCERTAIN, findings[3].verdict)
    }

    @Test fun extraProductsAndIncompleteCoverageAreReported() {
        val observed = actual(alignedRows() + actualSlot(3, 1, "SOY", 1, alignment = "EXTRA"), complete = false)
        val findings = compareDisplays(approved, observed)
        assertEquals(Verdict.UNCERTAIN, findings.first().verdict)
        assertEquals(Verdict.MISMATCH, findings.last().verdict)
        assertEquals(3, findings.last().observed?.position?.shelf)
        assertEquals(Verdict.UNCERTAIN, compareDisplays(approved.copy(complete = false), observed).last().verdict)
    }

    @Test fun badSkuDuplicatePositionDuplicateImageRegionAndInvalidBoxAreRejected() {
        val rows = alignedRows()
        assertThrows(IllegalArgumentException::class.java) { actual(rows + rows.first()) }
        assertThrows(IllegalArgumentException::class.java) { actual(rows + actualSlot(1, 1, "SOY", 1, alignment = "EXTRA")) }
        assertThrows(IllegalArgumentException::class.java) { actual(listOf(actualSlot(1, 1, "MADE-UP", 1))) }
        assertThrows(IllegalArgumentException::class.java) { actual(rows.map { it.replace("\"right\":410", "\"right\":1100") }) }
        assertThrows(IllegalArgumentException::class.java) { actual(rows.map { it.replace(",\"facings\":2", "") }) }
    }

    @Test fun importedSkuMetadataMustBeNonemptyAndUnique() {
        val product = """{"sku":"OAT","name":"Oat drink","visualNotes":"Blue stripe"}"""
        assertEquals("Blue stripe", parseCatalog("""{"products":[$product]}""").single().visualNotes)
        assertThrows(IllegalArgumentException::class.java) { parseCatalog("""{"products":[]}""") }
        assertThrows(IllegalArgumentException::class.java) { parseCatalog("""{"products":[$product,$product]}""") }
    }

    private fun alignedRows() = approvedRows.map { it.replaceFirst("{", "{\"alignment\":\"PLANNED\",") }

    private fun actual(rows: List<String>, complete: Boolean = true) = parseDisplay(display(rows, complete), skuIds, keys)

    private fun display(rows: List<String>, complete: Boolean = true) =
        """{"complete":$complete,"coverageEvidence":"Full-display fixture","slots":[${rows.joinToString()}]}"""

    private fun actualSlot(shelf: Int, position: Int, sku: String?, facings: Int?, presence: String = "IDENTIFIED", alignment: String = "PLANNED") =
        slot(shelf, position, sku, facings, presence).replaceFirst("{", "{\"alignment\":\"$alignment\",")

    private fun slot(shelf: Int, position: Int, sku: String?, facings: Int?, presence: String = "IDENTIFIED"): String {
        val left = (position - 1) * 250 + 10
        val top = (shelf - 1) * 250 + 10
        val skuJson = sku?.let { "\"$it\"" } ?: "null"
        return """{"shelf":$shelf,"position":$position,"presence":"$presence","sku":$skuJson,"facings":$facings,
            "box":{"left":$left,"top":$top,"right":${left + 150},"bottom":${top + 175}},"evidence":"Fixture evidence"}"""
    }
}
