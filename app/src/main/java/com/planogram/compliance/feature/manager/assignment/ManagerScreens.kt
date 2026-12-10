package com.planogram.compliance.feature.manager.assignment

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import com.planogram.compliance.app.Workspace
import com.planogram.compliance.domain.model.Assignment
import com.planogram.compliance.domain.model.AssignmentStatus
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import java.util.UUID
import com.planogram.compliance.domain.model.Display
import com.planogram.compliance.domain.model.Planogram
import com.planogram.compliance.domain.model.Session
import com.planogram.compliance.domain.model.Store
import com.planogram.compliance.ui.components.*

@Composable
internal fun ManagerDashboard(state: Workspace, openAssignment: () -> Unit, openVisit: (String) -> Unit) {
    Heading("Assignments", "Track store visits and assign the next display.")
    Section {
        Text("Visit status", style = MaterialTheme.typography.titleMedium)
        AssignmentStatus.entries.forEach { status ->
            Text("${status.label} · ${state.visits.count { it.status == status }}")
        }
    }
    PrimaryAction("New assignment", !state.loading && state.plans.isNotEmpty(), openAssignment)
    if (!state.loading && state.error == null && state.visits.isEmpty()) Text("No assignments yet.")
    state.visits.asReversed().forEach { visit ->
        Section {
            AssignmentSummary(visit)
            TextButton(onClick = { openVisit(visit.id) }) { Text("View assignment ${visit.id}") }
        }
    }
}

@Composable
internal fun AssignmentSummary(visit: Assignment) {
    Text(visit.display.name, style = MaterialTheme.typography.titleMedium)
    Text("${visit.store.name} · ${visit.status.label}")
    Text("Assignment ${visit.id}")
    Text("${visit.planogram.id} · v${visit.planogram.version}")
    Text("Merchandiser ${visit.merchandiserId}")
}

@Composable
internal fun AssignmentEditor(state: Workspace, assign: (Store, Display, Planogram, Session, String) -> Unit) {
    val requestId = rememberSaveable { UUID.randomUUID().toString() }
    var storeId by rememberSaveable { mutableStateOf<String?>(null) }
    var displayId by rememberSaveable { mutableStateOf<String?>(null) }
    var planId by rememberSaveable { mutableStateOf<String?>(null) }
    var personId by rememberSaveable { mutableStateOf<String?>(null) }
    val store = state.stores.find { it.id == storeId }
    val display = store?.displays?.find { it.id == displayId }
    val plan = state.plans.find { "${it.key.id}:${it.key.version}" == planId }
    val merchandiser = state.merchandisers.find { it.userId == personId }

    Heading("New assignment")
    Options("Store", state.stores.map { it.id to it.name }, storeId) { storeId = it; displayId = null }
    if (store != null) Options("Display", store.displays.map { it.id to it.name }, displayId) { displayId = it }
    Options("Planogram version", state.plans.asReversed().map {
        "${it.key.id}:${it.key.version}" to "${it.name} · v${it.key.version}"
    }, planId) { planId = it }
    Options("Merchandiser", state.merchandisers.map { it.userId to it.userId }, personId) { personId = it }
    PrimaryAction("Assign visit", !state.loading && store != null && display != null && plan != null && merchandiser != null) {
        if (store != null && display != null && plan != null && merchandiser != null) assign(store, display, plan, merchandiser, requestId)
    }
}

@Composable
private fun Options(title: String, options: List<Pair<String, String>>, selected: String?, select: (String) -> Unit) {
    Section {
        Text(title)
        androidx.compose.foundation.layout.Column(Modifier.selectableGroup()) {
            options.forEach { (id, label) ->
                Row(
                    Modifier.fillMaxWidth().selectable(selected = selected == id, role = Role.RadioButton, onClick = { select(id) }),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected == id, onClick = null)
                    Text(label)
                }
            }
        }
    }
}
