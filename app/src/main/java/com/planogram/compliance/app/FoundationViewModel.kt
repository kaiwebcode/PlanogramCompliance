package com.planogram.compliance.app

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.planogram.compliance.domain.model.*
import com.planogram.compliance.domain.repository.Repositories
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal data class Workspace(
    val loading: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val products: List<Product> = emptyList(),
    val plans: List<Planogram> = emptyList(),
    val stores: List<Store> = emptyList(),
    val merchandisers: List<Session> = emptyList(),
    val visits: List<Assignment> = emptyList(),
    val completedWrite: String? = null,
    val visit: Assignment? = null,
    val layout: Planogram? = null,
    val audit: Audit? = null,
    val evidence: Evidence? = null,
)

internal class FoundationViewModel(
    private val repositories: Repositories,
    private val session: Session,
) : ViewModel() {
    private val mutableState = MutableStateFlow(Workspace(loading = true))
    val state = mutableState.asStateFlow()
    private var active: Job? = null

    fun dashboard() = operation(replace = true) {
        when (session.role) {
            Role.ADMIN -> it.copy(plans = repositories.planograms.planograms(session).first(), products = repositories.products.products())
            Role.MANAGER -> it.copy(
                plans = repositories.planograms.planograms(session).first(),
                stores = repositories.assignments.stores(session),
                merchandisers = repositories.assignments.merchandisers(session),
                visits = repositories.assignments.managedVisits(session).first(),
            )
            Role.MERCHANDISER -> it.copy(visits = repositories.assignments.visits(session).first(), visit = null, audit = null, evidence = null)
        }
    }

    fun save(source: PlanogramKey?, name: String, shelves: List<Shelf>, requestId: String) = operation {
        val saved = repositories.planograms.save(session, source, name, shelves, requestId)
        it.copy(plans = repositories.planograms.planograms(session).first(),
            message = "Saved ${saved.name} · ${saved.key.id} · v${saved.key.version}", completedWrite = saved.key.id)
    }

    fun assign(store: Store, display: Display, planogram: Planogram, merchandiser: Session, requestId: String) = operation {
        val result = repositories.assignments.assign(session, store.id, display.id, planogram.key, merchandiser.userId, requestId)
        val assignment = result.assignment
        val description = if (result.reusedActive) "Existing active assignment" else "Assigned ${assignment.display.name}"
        it.copy(visits = repositories.assignments.managedVisits(session).first(),
            message = "$description · ${assignment.id}", completedWrite = assignment.id)
    }

    fun visit(id: String) {
        mutableState.update { it.copy(visit = null, layout = null, audit = null, evidence = null) }
        operation(replace = true) {
            val visit = checkNotNull(repositories.assignments.visit(session, id)) { "This visit is unavailable." }
            val plan = checkNotNull(repositories.planograms.planogram(session, visit.planogram)) { "The assigned layout is unavailable." }
            val audit = repositories.audits.auditForVisit(session, visit.id)
            it.copy(visit = visit, layout = plan, audit = audit)
        }
    }

    fun checkIn() = operation {
        val visit = checkNotNull(it.visit)
        it.copy(audit = repositories.audits.checkIn(session, visit.id))
    }

    fun capture(stage: CaptureStage) = operation {
        val audit = checkNotNull(it.audit)
        it.copy(evidence = repositories.audits.capture(session, audit.id, stage))
    }

    fun analyze() = operation {
        val audit = checkNotNull(it.audit)
        val evidence = checkNotNull(it.evidence)
        val id = repositories.analyses.start(session, AnalysisRequest(audit.id, audit.planogram, evidence, evidence.id))
        val result = checkNotNull(repositories.analyses.observe(session, id)
            .firstOrNull { result -> result.status != AnalysisStatus.PROCESSING })
        check(result.status != AnalysisStatus.FAILED) { "Analysis failed. Try the sample again." }
        it.copy(audit = repositories.audits.record(session, result), evidence = null)
    }

    fun verify(result: AnalysisResult) = operation {
        val verified = repositories.analyses.verify(session, result.id)
        it.copy(audit = repositories.audits.record(session, verified))
    }

    fun submit() = operation {
        val audit = checkNotNull(it.audit)
        val pair = checkNotNull(audit.before).id to checkNotNull(audit.after).id
        val requestId = "submit:${audit.id}:${pair.first}:${pair.second}"
        it.copy(audit = repositories.audits.submit(session, audit.id, pair.first, pair.second, requestId))
    }

    fun clearFeedback() {
        mutableState.update { it.copy(error = null, message = null) }
    }

    fun consumeWrite() {
        mutableState.update { it.copy(completedWrite = null) }
    }

    private fun operation(replace: Boolean = false, block: suspend (Workspace) -> Workspace) {
        if (active?.isActive == true && !replace) return
        active?.cancel()
        val previous = mutableState.value.copy(loading = false, error = null,
            message = if (replace) mutableState.value.message else null)
        mutableState.value = previous.copy(loading = true)
        active = viewModelScope.launch {
            try {
                mutableState.value = block(previous)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IllegalArgumentException) {
                mutableState.value = previous.copy(error = failure.message ?: "Check the entered values and try again.")
            } catch (_: Exception) {
                mutableState.value = previous.copy(error = "The demo could not complete that action. Try again.")
            }
        }
    }
}
