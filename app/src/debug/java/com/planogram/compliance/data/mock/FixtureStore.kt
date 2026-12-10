package com.planogram.compliance.data.mock

import com.planogram.compliance.domain.model.*
import com.planogram.compliance.domain.repository.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map

internal class FixtureStore(
    private val merchandiser: Session,
    private val uncertainBefore: Boolean = false,
    private val activePolicy: ActiveAssignmentPolicy = ActiveAssignmentPolicy.REUSE_EXISTING,
) :
    ProductRepository, PlanogramRepository, AssignmentRepository, AuditRepository, AnalysisRepository {

    private val lock = Any()
    private var sequence = 0
    private fun id(kind: String) = "DEMO-$kind-${++sequence}"
    private val catalogue = listOf(
        Product("SKU-A", "Gum"), Product("SKU-B", "Mint"),
        Product("SKU-C", "Candy"), Product("SKU-D", "Bar"),
    )
    private val fixtureStore = Store("DEMO-ST-01", "Store 01", listOf(Display("ACG898", "Checkout ACG898")))
    private val fixturePlan = Planogram(
        PlanogramKey("DEMO-POG-01", 1), "Checkout layout",
        listOf(Shelf(1, listOf("SKU-A", "SKU-A", "SKU-B")), Shelf(2, listOf("SKU-C", "SKU-C", "SKU-D"))),
    )
    private val plans = MutableStateFlow(listOf(fixturePlan))
    private val assignments = MutableStateFlow(listOf(
        Assignment("DEMO-ASG-01", fixtureStore, fixtureStore.displays.first(), fixturePlan.key, merchandiser.userId),
    ))
    private data class PlanWrite(val source: PlanogramKey?, val name: String, val shelves: List<Shelf>)
    private data class VisitWrite(val store: String, val display: String, val plan: PlanogramKey, val person: String)
    private val planWrites = mutableMapOf<Pair<String, String>, Pair<PlanWrite, Planogram>>()
    private val visitWrites = mutableMapOf<Pair<String, String>, Pair<VisitWrite, AssignmentWrite>>()
    private val audits = mutableMapOf<String, Audit>()
    private val captures = mutableMapOf<Pair<String, CaptureStage>, Evidence>()
    private val analyses = mutableMapOf<String, AnalysisResult>()
    private val requests = mutableMapOf<Pair<String, String>, Pair<AnalysisRequest, String>>()
    private val submissions = mutableMapOf<Pair<String, String>, Pair<String, String>>()

    override suspend fun products() = catalogue

    override fun planograms(session: Session): Flow<List<Planogram>> {
        check(session.role == Role.ADMIN || session.role == Role.MANAGER)
        return plans
    }

    override suspend fun planogram(session: Session, key: PlanogramKey): Planogram? = synchronized(lock) {
        val allowed = session.role != Role.MERCHANDISER ||
            assignments.value.any { it.planogram == key && it.merchandiserId == session.userId }
        plans.value.firstOrNull { allowed && it.key == key }
    }

    override suspend fun save(
        session: Session, source: PlanogramKey?, name: String, shelves: List<Shelf>, requestId: String?,
    ): Planogram =
        synchronized(lock) {
            check(session.role == Role.ADMIN)
            require(name.isNotBlank()) { "Enter a planogram name." }
            val draft = PlanWrite(source, name.trim(), shelves.map { it.copy(orderedFacings = it.orderedFacings.toList()) })
            val request = requestId?.let { session.userId to it }
            request?.let(planWrites::get)?.let { (previous, result) ->
                require(previous == draft) { "This save request belongs to another draft." }
                return@synchronized result
            }
            require(shelves.isNotEmpty() && shelves.map { it.number }.distinct().size == shelves.size)
            require(shelves.all { shelf ->
                shelf.number > 0 && shelf.orderedFacings.isNotEmpty() &&
                    shelf.orderedFacings.all { sku -> catalogue.any { it.sku == sku } }
            }) { "Enter valid SKU facings for every shelf." }
            val key = if (source == null) PlanogramKey(id("POG"), 1) else {
                require(plans.value.any { it.key == source })
                val latest = plans.value.filter { it.key.id == source.id }.maxOf { it.key.version }
                PlanogramKey(source.id, latest + 1)
            }
            Planogram(key, draft.name, draft.shelves).also {
                plans.value = plans.value + it
                if (request != null) planWrites[request] = draft to it
            }
        }

    override suspend fun stores(session: Session): List<Store> {
        check(session.role == Role.MANAGER)
        return listOf(fixtureStore)
    }

    override suspend fun merchandisers(session: Session): List<Session> {
        check(session.role == Role.MANAGER)
        return listOf(merchandiser)
    }

    override fun visits(session: Session): Flow<List<Assignment>> = assignments.map { all ->
        all.filter { session.role == Role.MERCHANDISER && it.merchandiserId == session.userId }
    }

    override fun managedVisits(session: Session): Flow<List<Assignment>> {
        check(session.role == Role.MANAGER)
        return assignments
    }

    override suspend fun visit(session: Session, id: String): Assignment? = assignments.value.firstOrNull {
        session.role == Role.MERCHANDISER && it.id == id && it.merchandiserId == session.userId
    }

    override suspend fun assign(
        session: Session, storeId: String, displayId: String, planogram: PlanogramKey, merchandiserId: String,
        requestId: String?,
    ): AssignmentWrite = synchronized(lock) {
        check(session.role == Role.MANAGER)
        val draft = VisitWrite(storeId, displayId, planogram, merchandiserId)
        val request = requestId?.let { session.userId to it }
        request?.let(visitWrites::get)?.let { (previous, result) ->
            require(previous == draft) { "This assignment request belongs to another draft." }
            val current = assignments.value.single { it.id == result.assignment.id }
            return@synchronized result.copy(assignment = current)
        }
        require(storeId == fixtureStore.id && merchandiserId == merchandiser.userId)
        require(plans.value.any { it.key == planogram })
        val display = fixtureStore.displays.single { it.id == displayId }
        val existing = assignments.value.firstOrNull {
            it.status != AssignmentStatus.SUBMITTED &&
                VisitWrite(it.store.id, it.display.id, it.planogram, it.merchandiserId) == draft
        }
        val result = if (existing != null && activePolicy == ActiveAssignmentPolicy.REUSE_EXISTING) {
            AssignmentWrite(existing, reusedActive = true)
        } else {
            val created = Assignment(id("ASG"), fixtureStore, display, planogram, merchandiserId)
            assignments.value = assignments.value + created
            AssignmentWrite(created)
        }
        if (request != null) visitWrites[request] = draft to result
        result
    }

    override suspend fun auditForVisit(session: Session, assignmentId: String): Audit? {
        if (visit(session, assignmentId) == null) return null
        return synchronized(lock) { audits.values.firstOrNull { it.assignmentId == assignmentId } }
    }

    override suspend fun checkIn(session: Session, assignmentId: String): Audit {
        val assignment = checkNotNull(visit(session, assignmentId)) { "This visit is unavailable." }
        return synchronized(lock) {
            audits.values.firstOrNull { it.assignmentId == assignmentId }
                ?: Audit(id("AUD"), assignmentId, assignment.planogram, checkedIn = true).also {
                    audits[it.id] = it
                    updateStatus(assignmentId, AssignmentStatus.IN_PROGRESS)
                }
        }
    }

    private fun updateStatus(id: String, status: AssignmentStatus) {
        assignments.value = assignments.value.map { if (it.id == id) it.copy(status = status) else it }
    }

    private fun ownedAudit(session: Session, auditId: String): Audit {
        val audit = checkNotNull(audits[auditId])
        check(session.role == Role.MERCHANDISER && assignments.value.any {
            it.id == audit.assignmentId && it.merchandiserId == session.userId
        })
        return audit
    }

    override suspend fun capture(session: Session, auditId: String, stage: CaptureStage): Evidence = synchronized(lock) {
        val audit = ownedAudit(session, auditId)
        check(audit.checkedIn && !audit.submitted)
        check(stage == CaptureStage.BEFORE || audit.before?.verified == true)
        Evidence(id("IMG"), stage).also { captures[auditId to stage] = it }
    }

    override suspend fun start(session: Session, request: AnalysisRequest): String = synchronized(lock) {
        val audit = ownedAudit(session, request.auditId)
        check(audit.checkedIn && !audit.submitted && audit.planogram == request.planogram)
        val key = audit.id to request.requestId
        requests[key]?.let { (original, analysisId) ->
            require(original == request)
            return@synchronized analysisId
        }
        check(captures[audit.id to request.evidence.stage] == request.evidence)
        val layout = plans.value.single { it.key == audit.planogram }
        val sample = sampleAnalysis(id("AN"), request, layout)
        val firstBefore = sample.evidence.stage == CaptureStage.BEFORE &&
            requests.values.none { (prior, _) -> prior.auditId == audit.id && prior.evidence.stage == CaptureStage.BEFORE }
        val result = if (uncertainBefore && firstBefore) {
            sample.copy(
                status = AnalysisStatus.NEEDS_VERIFICATION,
                positions = sample.positions.mapIndexed { index, position ->
                    if (index == 0) position.copy(actualSku = null, state = PositionState.UNKNOWN) else position
                },
                positionScore = null,
            )
        } else sample
        analyses[result.id] = result
        requests[key] = request to result.id
        result.id
    }

    override fun observe(session: Session, analysisId: String): Flow<AnalysisResult> = flow {
        val result = synchronized(lock) {
            val found = checkNotNull(analyses[analysisId])
            ownedAudit(session, found.auditId)
            found
        }
        emit(result.copy(status = AnalysisStatus.PROCESSING, positionScore = null))
        delay(250)
        emit(result)
    }

    override suspend fun verify(session: Session, analysisId: String): AnalysisResult = synchronized(lock) {
        val result = checkNotNull(analyses[analysisId])
        val audit = ownedAudit(session, result.auditId)
        check(!audit.submitted)
        if (result.status != AnalysisStatus.NEEDS_VERIFICATION) return@synchronized result
        check(captures[audit.id to result.evidence.stage] == result.evidence)
        val layout = plans.value.single { it.key == audit.planogram }
        val request = AnalysisRequest(audit.id, audit.planogram, result.evidence, result.evidence.id)
        sampleAnalysis(result.id, request, layout).also { analyses[result.id] = it }
    }

    override suspend fun record(session: Session, result: AnalysisResult): Audit = synchronized(lock) {
        val audit = ownedAudit(session, result.auditId)
        require(analyses[result.id] == result && captures[audit.id to result.evidence.stage] == result.evidence)
        audit.record(result).also { audits[it.id] = it }
    }

    override suspend fun submit(
        session: Session, auditId: String, beforeId: String, afterId: String, requestId: String,
    ): Audit = synchronized(lock) {
        val audit = ownedAudit(session, auditId)
        val key = auditId to requestId
        val evidence = beforeId to afterId
        submissions[key]?.let {
            require(it == evidence)
            return@synchronized audit
        }
        require(audit.canSubmit && audit.before?.id == beforeId && audit.after?.id == afterId)
        require(captures[audit.id to CaptureStage.BEFORE] == audit.before?.evidence)
        require(captures[audit.id to CaptureStage.AFTER] == audit.after?.evidence)
        audit.copy(submitted = true).also {
            audits[auditId] = it
            submissions[key] = evidence
            updateStatus(audit.assignmentId, AssignmentStatus.SUBMITTED)
        }
    }
}
