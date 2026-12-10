package com.planogram.compliance.data.mock

import com.planogram.compliance.domain.model.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PhaseTwoIntegrityTest {
    private val admin = Session("DEMO-ADMIN", Role.ADMIN)
    private val manager = Session("DEMO-MANAGER", Role.MANAGER)
    private val person = Session("DEMO-MERCHANDISER", Role.MERCHANDISER)
    private val fixtures = FixtureStore(person)

    @Test fun planogramRetriesReturnTheSameImmutableVersion() = runBlocking {
        val shelves = listOf(Shelf(1, listOf("SKU-A", "SKU-A", "SKU-C")))
        val first = fixtures.save(admin, null, "Display", shelves, "create")
        assertEquals(first, fixtures.save(admin, null, "Display", shelves, "create"))
        assertTrue(runCatching { fixtures.save(admin, null, "Other", shelves, "create") }.isFailure)

        val altered = listOf(Shelf(1, listOf("SKU-C", "SKU-A", "SKU-A")))
        val second = fixtures.save(admin, first.key, first.name, altered, "revise")
        assertEquals(first.key.id, second.key.id)
        assertEquals(2, second.key.version)
        assertEquals(second, fixtures.save(admin, first.key, first.name, altered, "revise"))
        assertEquals(shelves, fixtures.planogram(admin, first.key)?.shelves)
        assertEquals(2, fixtures.planograms(admin).first().count { it.key.id == first.key.id })
    }

    @Test fun activeAssignmentPolicyReusesIdenticalVisits() = runBlocking {
        val initial = fixtures.visits(person).first().single()
        val first = assign(fixtures, initial, "assign")
        assertTrue(first.reusedActive)
        assertEquals(initial.id, first.assignment.id)
        assertEquals(first, assign(fixtures, initial, "assign"))
        assertEquals(1, fixtures.managedVisits(manager).first().size)

        val permissive = FixtureStore(person, activePolicy = ActiveAssignmentPolicy.ALLOW_NEW)
        val separate = assign(permissive, initial, "second")
        assertFalse(separate.reusedActive)
        assertNotEquals(initial.id, separate.assignment.id)
        assertEquals(separate, assign(permissive, initial, "second"))
        assertEquals(2, permissive.managedVisits(manager).first().size)
    }

    @Test fun submittedAssignmentPermitsNewVisitAndRetainsItsStatus() = runBlocking {
        val visit = fixtures.visits(person).first().single()
        assertEquals(AssignmentStatus.ASSIGNED, visit.status)
        val audit = fixtures.checkIn(person, visit.id)
        assertEquals(AssignmentStatus.IN_PROGRESS, fixtures.managedVisits(manager).first().single().status)
        val before = result(audit, CaptureStage.BEFORE)
        fixtures.record(person, before)
        val after = result(audit, CaptureStage.AFTER)
        fixtures.record(person, after)
        val submitted = fixtures.submit(person, audit.id, before.id, after.id, "submit")
        assertEquals(submitted, fixtures.submit(person, audit.id, before.id, after.id, "submit"))
        assertEquals(AssignmentStatus.SUBMITTED, fixtures.visits(person).first().single().status)
        assertEquals(submitted, fixtures.auditForVisit(person, visit.id))
        assertNull(fixtures.auditForVisit(manager, visit.id))
        val next = assign(fixtures, visit, "next")
        assertNotEquals(visit.id, next.assignment.id)
        assertEquals(AssignmentStatus.ASSIGNED, next.assignment.status)
        assertEquals(2, fixtures.managedVisits(manager).first().size)
    }

    @Test fun retakingUncertainEvidenceRejectsItsOldAnalysis() = runBlocking {
        val store = FixtureStore(person, uncertainBefore = true)
        val audit = store.checkIn(person, store.visits(person).first().single().id)
        val oldPhoto = store.capture(person, audit.id, CaptureStage.BEFORE)
        val oldId = store.start(person, AnalysisRequest(audit.id, audit.planogram, oldPhoto, oldPhoto.id))
        val old = store.observe(person, oldId).last()
        assertFalse(old.verified)
        store.record(person, old)

        val newPhoto = store.capture(person, audit.id, CaptureStage.BEFORE)
        assertTrue(runCatching { store.verify(person, old.id) }.isFailure)
        val newId = store.start(person, AnalysisRequest(audit.id, audit.planogram, newPhoto, newPhoto.id))
        val updated = store.observe(person, newId).last()
        assertTrue(updated.verified)
        assertEquals(newPhoto, store.record(person, updated).before?.evidence)
    }

    private suspend fun assign(store: FixtureStore, visit: Assignment, request: String) =
        store.assign(manager, visit.store.id, visit.display.id, visit.planogram, person.userId, request)

    private suspend fun result(audit: Audit, stage: CaptureStage): AnalysisResult {
        val evidence = fixtures.capture(person, audit.id, stage)
        val id = fixtures.start(person, AnalysisRequest(audit.id, audit.planogram, evidence, evidence.id))
        return fixtures.observe(person, id).last()
    }
}
