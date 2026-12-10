package com.planogram.compliance.domain.repository

import com.planogram.compliance.domain.model.*
import kotlinx.coroutines.flow.Flow

interface ProductRepository {
    suspend fun products(): List<Product>
}

interface PlanogramRepository {
    fun planograms(session: Session): Flow<List<Planogram>>
    suspend fun planogram(session: Session, key: PlanogramKey): Planogram?
    suspend fun save(session: Session, source: PlanogramKey?, name: String, shelves: List<Shelf>, requestId: String? = null): Planogram
}

interface AssignmentRepository {
    suspend fun stores(session: Session): List<Store>
    suspend fun merchandisers(session: Session): List<Session>
    fun visits(session: Session): Flow<List<Assignment>>
    fun managedVisits(session: Session): Flow<List<Assignment>>
    suspend fun visit(session: Session, id: String): Assignment?
    suspend fun assign(
        session: Session, storeId: String, displayId: String, planogram: PlanogramKey, merchandiserId: String,
        requestId: String? = null,
    ): AssignmentWrite
}

interface AuditRepository {
    suspend fun auditForVisit(session: Session, assignmentId: String): Audit?
    suspend fun checkIn(session: Session, assignmentId: String): Audit
    suspend fun capture(session: Session, auditId: String, stage: CaptureStage): Evidence
    suspend fun record(session: Session, result: AnalysisResult): Audit
    suspend fun submit(session: Session, auditId: String, beforeId: String, afterId: String, requestId: String): Audit
}

interface AnalysisRepository {
    suspend fun start(session: Session, request: AnalysisRequest): String
    fun observe(session: Session, analysisId: String): Flow<AnalysisResult>
    suspend fun verify(session: Session, analysisId: String): AnalysisResult
}

data class Repositories(
    val products: ProductRepository,
    val planograms: PlanogramRepository,
    val assignments: AssignmentRepository,
    val audits: AuditRepository,
    val analyses: AnalysisRepository,
)


data class AssignmentWrite(val assignment: Assignment, val reusedActive: Boolean = false)
