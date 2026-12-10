package com.planogram.compliance.feature.merchandiser.audit

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.res.painterResource
import com.planogram.compliance.domain.model.PositionState
import com.planogram.compliance.domain.model.Shelf
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import com.planogram.compliance.R
import com.planogram.compliance.app.FoundationViewModel
import com.planogram.compliance.app.Workspace
import com.planogram.compliance.domain.model.AnalysisResult
import com.planogram.compliance.domain.model.CaptureStage
import com.planogram.compliance.domain.model.ResultSource
import com.planogram.compliance.ui.components.*
import java.text.NumberFormat

@Composable
internal fun MerchandiserDashboard(state: Workspace, openVisit: (String) -> Unit) {
    Heading("My assignments", "Open an assigned display to begin the shelf audit.")
    if (!state.loading && state.error == null && state.visits.isEmpty()) Text("No visits assigned.")
    state.visits.forEach { visit ->
        Section {
            Text("${visit.store.name} · ${visit.display.name}")
            Text("${visit.id} · ${visit.status.label}")
            Text("Planogram ${visit.planogram.id} · v${visit.planogram.version}")
            TextButton(onClick = { openVisit(visit.id) }) { Text("Open visit") }
        }
    }
}

@Composable
internal fun AuditScreen(state: Workspace, model: FoundationViewModel) {
    val visit = state.visit ?: return
    val audit = state.audit
    val evidence = state.evidence
    Heading(visit.display.name, "${visit.store.name} · Assigned planogram v${visit.planogram.version}")
    Section {
        Text("Expected layout", style = MaterialTheme.typography.titleMedium)
        state.layout?.let { ShelfVisuals(it.shelves) }
    }
    if (audit == null) {
        Icon(painterResource(android.R.drawable.ic_menu_mylocation), contentDescription = null)
        Text("Simulated GPS check-in · ${visit.id}")
        PrimaryAction("Use sample check-in", !state.loading, model::checkIn)
        return
    }
    Text("Sample check-in verified")
    val shelves = state.layout?.shelves.orEmpty()
    audit.before?.let { ResultCard("Before", it, shelves) }
    audit.after?.let { ResultCard("After", it, shelves) }
    if (audit.submitted) {
        Text("Demo audit submitted", style = MaterialTheme.typography.headlineSmall)
        Text("Audit ${audit.id} · Assignment ${visit.id}")
        Text("Before ${audit.before?.id} · After ${audit.after?.id}")
        return
    }
    if (evidence != null) {
        val before = evidence.stage == CaptureStage.BEFORE
        Section {
            Icon(painterResource(android.R.drawable.ic_menu_camera), contentDescription = null)
            Text(if (before) "Before · sample shelf capture" else "After · sample shelf capture")
            val sample = if (before) R.drawable.sample_shelf_before else R.drawable.sample_shelf_after
            AsyncImage(model = sample, contentDescription = "Synthetic shelf illustration", modifier = Modifier.fillMaxWidth())
            PrimaryAction("Run mock analysis", !state.loading, model::analyze)
        }
        return
    }
    val unresolved = audit.after?.takeUnless { it.verified } ?: audit.before?.takeUnless { it.verified }
    if (unresolved != null) {
        PrimaryAction("Confirm sample detection", !state.loading) { model.verify(unresolved) }
        TextButton(onClick = { model.capture(unresolved.evidence.stage) }, enabled = !state.loading) { Text("Retake sample") }
    } else if (audit.before == null) {
        PrimaryAction("Use sample before capture", !state.loading) { model.capture(CaptureStage.BEFORE) }
    } else if (audit.after == null) {
        Text("Correct the shelf using the sample findings, then capture the updated display.")
        PrimaryAction("Use sample after capture", !state.loading) { model.capture(CaptureStage.AFTER) }
    } else {
        PrimaryAction("Submit demo audit", audit.canSubmit && !state.loading, model::submit)
    }
}

@Composable
private fun ResultCard(stage: String, result: AnalysisResult, shelves: List<Shelf>) {
    Section {
        val label = if (result.source == ResultSource.MOCK) "Mock analysis" else "Backend analysis"
        Text("$stage · $label", style = MaterialTheme.typography.titleMedium)
        val score = result.positionScore
        if (score == null) Text("Score pending verification") else {
            val formatted = NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 }.format(score / 100.0)
            Text(formatted, style = MaterialTheme.typography.headlineSmall)
            LinearProgressIndicator(progress = { (score / 100).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text("${result.matchedPositions} of ${result.expectedFacings} matching positions")
        }
        if (result.verified && result.issues.isEmpty()) Text("No discrepancies in this sample.")
        Text("Actual shelf", style = MaterialTheme.typography.titleMedium)
        val illustrated = shelves.map { it.orderedFacings } ==
            listOf(listOf("SKU-A", "SKU-A", "SKU-B"), listOf("SKU-C", "SKU-C", "SKU-D"))
        if (illustrated && result.source == ResultSource.MOCK) {
            val sample = if (result.evidence.stage == CaptureStage.BEFORE) R.drawable.sample_shelf_before
                else R.drawable.sample_shelf_after
            SampleImageOverlay(sample, result.positions)
        }
        ShelfVisuals(shelves, result.positions)
        Text("Green: correct · Red: incorrect · Dashed red: missing · Amber: uncertain")
        result.positions.filter { it.state == PositionState.UNKNOWN }.forEach {
            Text("Shelf ${it.shelf}, position ${it.position}: confirm the uncertain detection or retake the sample.")
        }
        result.issues.forEach { issue ->
            Section {
                val title = when (issue.type) {
                    com.planogram.compliance.domain.model.IssueType.MISSING_SKU -> "Missing SKU"
                    com.planogram.compliance.domain.model.IssueType.WRONG_PLACEMENT -> "Incorrect placement"
                    com.planogram.compliance.domain.model.IssueType.FACING_MISMATCH -> "Facing mismatch"
                }
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(issue.description)
            }
        }
        Text("Analysis ${result.id}", style = MaterialTheme.typography.labelMedium)
    }
}
