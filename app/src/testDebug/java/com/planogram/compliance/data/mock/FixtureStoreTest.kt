package com.planogram.compliance.data.mock

import com.planogram.compliance.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class FixtureStoreTest {
    private val admin = Session("DEMO-ADMIN", Role.ADMIN)
    private val manager = Session("DEMO-MANAGER", Role.MANAGER)
    private val person = Session("DEMO-MERCHANDISER", Role.MERCHANDISER)
    private val fixtures = FixtureStore(person)

    @Test fun savedVersionsKeepShelfOrderAndAssignmentVersion() = runBlocking {
        val layout = fixtures.planograms(admin).first().single()
        val store = fixtures.stores(manager).single()
        val assigned = fixtures.assign(manager, store.id, store.displays.single().id, layout.key, person.userId)
        val edited = fixtures.save(admin, layout.key, "New checkout layout", listOf(Shelf(1, listOf("SKU-D", "SKU-D"))))

        assertEquals(2, edited.key.version)
        assertEquals(listOf("SKU-D", "SKU-D"), edited.shelves.single().orderedFacings)
        assertEquals(layout, fixtures.planogram(person, assigned.assignment.planogram))
        assertNull(fixtures.planogram(person, edited.key))
    }

    @Test fun unrelatedRolesAndIdentitiesCannotAccessVisits() = runBlocking {
        val own = fixtures.visits(person).first().single()
        val other = person.copy(userId = "DEMO-OTHER")
        assertTrue(fixtures.visits(other).first().isEmpty())
        assertNull(fixtures.visit(manager, own.id))
        assertTrue(runCatching { fixtures.checkIn(other, own.id) }.isFailure)
        assertTrue(runCatching { fixtures.save(manager, null, "Invalid", emptyList()) }.isFailure)
    }

    @Test fun workedExampleKeepsSeparateEvidenceAndSubmitsOnlyOnce() = runBlocking {
        val audit = checkIn(fixtures)
        assertFalse(audit.canSubmit)
        val before = analyze(fixtures, audit, CaptureStage.BEFORE)
        val afterBefore = fixtures.record(person, before)
        assertEquals(ResultSource.MOCK, before.source)
        assertEquals(4, before.matchedPositions)
        assertEquals(66.7, checkNotNull(before.positionScore), 0.05)
        assertEquals(listOf("SKU-B"), before.missingSkus)
        assertEquals("SKU-C", before.positions.single { it.state == PositionState.WRONG }.actualSku)
        assertEquals(IssueType.entries.toSet(), before.issues.map { it.type }.toSet())
        assertFalse(afterBefore.canSubmit)

        val after = analyze(fixtures, audit, CaptureStage.AFTER)
        assertNotEquals(before.evidence.id, after.evidence.id)
        assertNotEquals(before.id, after.id)
        assertEquals(100.0, checkNotNull(after.positionScore), 0.0)
        assertTrue(fixtures.record(person, after).canSubmit)
        val submitted = fixtures.submit(person, audit.id, before.id, after.id, "same-request")
        assertTrue(submitted.submitted)
        assertEquals(submitted, fixtures.submit(person, audit.id, before.id, after.id, "same-request"))
        assertTrue(runCatching { fixtures.submit(person, audit.id, after.id, before.id, "same-request") }.isFailure)
    }

    @Test fun unresolvedUncertaintyRequiresConfirmation() = runBlocking {
        val uncertain = FixtureStore(person, uncertainBefore = true)
        val audit = checkIn(uncertain)
        val before = analyze(uncertain, audit, CaptureStage.BEFORE)
        assertEquals(AnalysisStatus.NEEDS_VERIFICATION, before.status)
        assertNull(before.positionScore)
        assertTrue(before.positions.any { it.state == PositionState.UNKNOWN })
        uncertain.record(person, before)
        assertTrue(runCatching { uncertain.capture(person, audit.id, CaptureStage.AFTER) }.isFailure)
        val verified = uncertain.verify(person, before.id)
        assertTrue(verified.verified)
        assertFalse(uncertain.record(person, verified).canSubmit)
    }

    @Test fun retakePreventsSubmissionWithOldAfterEvidence() = runBlocking {
        val audit = checkIn(fixtures)
        val before = analyze(fixtures, audit, CaptureStage.BEFORE)
        fixtures.record(person, before)
        val after = analyze(fixtures, audit, CaptureStage.AFTER)
        fixtures.record(person, after)
        fixtures.capture(person, audit.id, CaptureStage.AFTER)
        assertTrue(runCatching { fixtures.submit(person, audit.id, before.id, after.id, "stale") }.isFailure)
    }

    private suspend fun checkIn(store: FixtureStore): Audit =
        store.checkIn(person, store.visits(person).first().single().id)

    private suspend fun analyze(store: FixtureStore, audit: Audit, stage: CaptureStage): AnalysisResult {
        val evidence = store.capture(person, audit.id, stage)
        val request = AnalysisRequest(audit.id, audit.planogram, evidence, evidence.id)
        val analysisId = store.start(person, request)
        assertEquals(analysisId, store.start(person, request))
        return store.observe(person, analysisId).last()
    }
}
