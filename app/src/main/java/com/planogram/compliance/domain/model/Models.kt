package com.planogram.compliance.domain.model

enum class Role(val label: String) { ADMIN("Admin"), MANAGER("Manager"), MERCHANDISER("Merchandiser") }
data class Session(val userId: String, val role: Role)
data class Product(val sku: String, val name: String, val referenceImage: String? = null)
data class Shelf(val number: Int, val orderedFacings: List<String>)
data class PlanogramKey(val id: String, val version: Int)
data class Planogram(val key: PlanogramKey, val name: String, val shelves: List<Shelf>)
data class Display(val id: String, val name: String)
data class Store(val id: String, val name: String, val displays: List<Display>)
data class Assignment(
    val id: String,
    val store: Store,
    val display: Display,
    val planogram: PlanogramKey,
    val merchandiserId: String,
    val status: AssignmentStatus = AssignmentStatus.ASSIGNED,
)
enum class AssignmentStatus(val label: String) {
    ASSIGNED("Assigned"), IN_PROGRESS("In progress"), SUBMITTED("Submitted"),
}
enum class ActiveAssignmentPolicy { REUSE_EXISTING, ALLOW_NEW }
enum class CaptureStage { BEFORE, AFTER }
enum class AnalysisStatus { PROCESSING, COMPLETED, NEEDS_VERIFICATION, FAILED }
enum class ResultSource { MOCK, BACKEND }
enum class PositionState { MATCH, WRONG, MISSING, UNKNOWN }
enum class IssueType { MISSING_SKU, WRONG_PLACEMENT, FACING_MISMATCH }
data class NormalizedBox(val x: Float, val y: Float, val width: Float, val height: Float)
data class PositionResult(
    val shelf: Int,
    val position: Int,
    val expectedSku: String,
    val actualSku: String?,
    val state: PositionState,
    val box: NormalizedBox? = null,
)
data class Issue(val type: IssueType, val description: String)
data class Evidence(val id: String, val stage: CaptureStage)
data class AnalysisRequest(
    val auditId: String,
    val planogram: PlanogramKey,
    val evidence: Evidence,
    val requestId: String,
)
data class AnalysisResult(
    val id: String,
    val auditId: String,
    val planogram: PlanogramKey,
    val evidence: Evidence,
    val status: AnalysisStatus,
    val source: ResultSource,
    val expectedFacings: Int,
    val matchedPositions: Int,
    val positionScore: Double?,
    val missingSkus: List<String>,
    val positions: List<PositionResult>,
    val issues: List<Issue>,
) {
    val verified: Boolean
        get() = status == AnalysisStatus.COMPLETED &&
            positionScore != null && positions.none { it.state == PositionState.UNKNOWN }
}

data class Audit(
    val id: String,
    val assignmentId: String,
    val planogram: PlanogramKey,
    val checkedIn: Boolean,
    val before: AnalysisResult? = null,
    val after: AnalysisResult? = null,
    val submitted: Boolean = false,
) {
    fun record(result: AnalysisResult): Audit {
        require(!submitted && result.auditId == id && result.planogram == planogram)
        return when (result.evidence.stage) {
            CaptureStage.BEFORE -> copy(before = result, after = null)
            CaptureStage.AFTER -> {
                require(before?.verified == true)
                copy(after = result)
            }
        }
    }

    val canSubmit: Boolean
        get() = checkedIn && !submitted && before?.verified == true && after?.verified == true
}
