package com.planogram.compliance.navigation

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.planogram.compliance.app.FoundationViewModel
import com.planogram.compliance.app.Workspace
import com.planogram.compliance.domain.model.Role
import com.planogram.compliance.feature.admin.planogram.AdminDashboard
import com.planogram.compliance.feature.admin.planogram.PlanogramEditor
import com.planogram.compliance.feature.manager.assignment.AssignmentEditor
import com.planogram.compliance.feature.manager.assignment.AssignmentSummary
import com.planogram.compliance.app.Variant
import com.planogram.compliance.ui.components.Heading
import com.planogram.compliance.feature.manager.assignment.ManagerDashboard
import com.planogram.compliance.feature.merchandiser.audit.AuditScreen
import com.planogram.compliance.feature.merchandiser.audit.MerchandiserDashboard
import com.planogram.compliance.ui.components.Feedback
import com.planogram.compliance.ui.components.Page

private const val HOME = "home"
private const val CREATE = "create-planogram"
private const val EDIT = "edit-planogram/{id}/{version}"
private const val ASSIGN = "new-assignment"
private const val MANAGED = "managed/{id}"
private const val AUDIT = "audit/{id}"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RoleGraph(role: Role, state: Workspace, model: FoundationViewModel, onExit: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    LaunchedEffect(route, state.completedWrite) {
        val id = state.completedWrite ?: return@LaunchedEffect
        if (route == CREATE || route == EDIT || route == ASSIGN) {
            model.consumeWrite()
            nav.popBackStack()
            if (route == ASSIGN) nav.navigate("managed/$id")
        }
    }
    Scaffold(topBar = {
        TopAppBar(
            title = {
                androidx.compose.foundation.layout.Column {
                    Text(role.label)
                    Text("Demo data", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            },
            navigationIcon = {
                if (route != null && route != HOME) TextButton(onClick = { nav.popBackStack() }) { Text("Back") }
            },
            actions = { TextButton(onClick = onExit) { Text("Switch role") } },
        )
    }) { padding ->
        NavHost(navController = nav, startDestination = HOME) {
            composable(HOME) {
                LaunchedEffect(Unit) { model.dashboard() }
                Page(padding) {
                    Feedback(state, retry = model::dashboard, dismiss = model::clearFeedback)
                    when (role) {
                        Role.ADMIN -> AdminDashboard(state, { nav.navigate(CREATE) }) {
                            nav.navigate("edit-planogram/${it.key.id}/${it.key.version}")
                        }
                        Role.MANAGER -> ManagerDashboard(state, { nav.navigate(ASSIGN) }) { nav.navigate("managed/$it") }
                        Role.MERCHANDISER -> {
                            MerchandiserDashboard(state) { nav.navigate("audit/$it") }
                            Variant.DeviceTools()
                        }
                    }
                }
            }
            when (role) {
                Role.ADMIN -> {
                    composable(CREATE) {
                        Page(padding) {
                            Feedback(state, dismiss = model::clearFeedback)
                            PlanogramEditor(state, null, model::save)
                        }
                    }
                    composable(EDIT) { edit ->
                        val id = edit.arguments?.getString("id")
                        val version = edit.arguments?.getString("version")?.toIntOrNull()
                        val selected = state.plans.find { it.key.id == id && it.key.version == version }
                        Page(padding) {
                            Feedback(state, dismiss = model::clearFeedback)
                            if (selected == null) Text("This planogram version is unavailable.")
                            else PlanogramEditor(state, selected, model::save)
                        }
                    }
                }
                Role.MANAGER -> {
                    composable(MANAGED) { detail ->
                        val id = detail.arguments?.getString("id")
                        Page(padding) {
                            Heading("Assignment details")
                            Feedback(state, dismiss = model::clearFeedback)
                            val assignment = state.visits.find { it.id == id }
                            if (assignment == null) Text("Assignment unavailable.") else AssignmentSummary(assignment)
                        }
                    }
                    composable(ASSIGN) {
                        Page(padding) {
                            Feedback(state, dismiss = model::clearFeedback)
                            AssignmentEditor(state, model::assign)
                        }
                    }
                }
                Role.MERCHANDISER -> composable(AUDIT) { audit ->
                    val id = audit.arguments?.getString("id").orEmpty()
                    LaunchedEffect(id) { if (model.state.value.visit?.id != id) model.visit(id) }
                    Page(padding) {
                        Feedback(state, retry = if (state.visit == null) ({ model.visit(id) }) else null, dismiss = model::clearFeedback)
                        AuditScreen(state, model)
                    }
                }
            }
        }
    }
}
