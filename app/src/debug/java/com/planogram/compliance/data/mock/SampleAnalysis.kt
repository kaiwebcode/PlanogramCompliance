package com.planogram.compliance.data.mock

import com.planogram.compliance.domain.model.*

internal fun sampleAnalysis(id: String, request: AnalysisRequest, layout: Planogram): AnalysisResult {
    val before = request.evidence.stage == CaptureStage.BEFORE
    val workedExample = layout.shelves.map { it.orderedFacings } ==
        listOf(listOf("SKU-A", "SKU-A", "SKU-B"), listOf("SKU-C", "SKU-C", "SKU-D"))
    val expected = layout.shelves.flatMap { shelf ->
        val row = layout.shelves.indexOf(shelf)
        val width = 1f / shelf.orderedFacings.size
        val height = 1f / layout.shelves.size
        shelf.orderedFacings.mapIndexed { index, sku ->
            PositionResult(shelf.number, index + 1, sku, sku, PositionState.MATCH,
                if (workedExample) NormalizedBox((34 + index * 92) / 320f,
                    (if (row == 0) 28 else 86) / 144f, 68 / 320f, (if (row == 0) 36 else 38) / 144f)
                else NormalizedBox(index * width, row * height, width, height))
        }
    }
    val positions = if (!before || expected.size < 2) expected else expected.mapIndexed { index, position ->
        when (index) {
            2 -> {
                val replacement = expected.firstOrNull { it.expectedSku == "SKU-C" && it.expectedSku != position.expectedSku }
                    ?: expected.firstOrNull { it.expectedSku != position.expectedSku }
                if (replacement == null) position else position.copy(actualSku = replacement.expectedSku, state = PositionState.WRONG)
            }
            expected.lastIndex - 1 -> position.copy(actualSku = null, state = PositionState.MISSING)
            else -> position
        }
    }
    val missing = positions.map { it.expectedSku }.distinct().filter { sku -> positions.none { it.actualSku == sku } }
    val matched = positions.count { it.state == PositionState.MATCH }
    val issues = buildList {
        missing.forEach { add(Issue(IssueType.MISSING_SKU, "$it is missing from the display.")) }
        positions.filter { it.state == PositionState.WRONG }.forEach {
            add(Issue(IssueType.WRONG_PLACEMENT, "Shelf ${it.shelf}, position ${it.position}: replace ${it.actualSku} with ${it.expectedSku}."))
        }
        positions.filter { it.state == PositionState.MISSING }.forEach {
            add(Issue(IssueType.FACING_MISMATCH, "Shelf ${it.shelf}, position ${it.position}: restore one ${it.expectedSku} facing."))
        }
    }
    return AnalysisResult(
        id, request.auditId, layout.key, request.evidence, AnalysisStatus.COMPLETED, ResultSource.MOCK,
        positions.size, matched, if (positions.isEmpty()) null else matched * 100.0 / positions.size, missing, positions, issues,
    )
}
