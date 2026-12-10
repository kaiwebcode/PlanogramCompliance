package com.planogram.compliance.app

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.planogram.compliance.domain.model.Session
import com.planogram.compliance.navigation.RoleGraph
import com.planogram.compliance.ui.components.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class FoundationContainer : ViewModel() {
    val repositories: com.planogram.compliance.domain.repository.Repositories? = Variant.repositories()
    val sessions = Variant.sessions
    private val selected = MutableStateFlow<Session?>(null)
    val active = selected.asStateFlow()
    val roleOwner = object : ViewModelStoreOwner {
        override val viewModelStore = ViewModelStore()
    }

    fun select(session: Session?) {
        require(session == null || session in sessions)
        roleOwner.viewModelStore.clear()
        selected.value = session
    }

    override fun onCleared() {
        roleOwner.viewModelStore.clear()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FoundationApp(container: FoundationContainer = viewModel()) {
    val session by container.active.collectAsStateWithLifecycle()
    val repositories = container.repositories
    val current = session
    if (current == null || repositories == null) {
        Scaffold(topBar = { TopAppBar(title = { Text("Planogram Compliance") }) }) { padding ->
            Page(padding) {
                Heading("AI-Powered Planogram Compliance")
                if (container.sessions.isEmpty()) {
                    Text("Sign-in is unavailable in this build.")
                } else {
                    Text("Demo data · Choose a sample role", color = MaterialTheme.colorScheme.primary)
                    container.sessions.forEach { role ->
                        PrimaryAction(role.role.label) { container.select(role) }
                    }
                }
            }
        }
    } else {
        key(current.userId) {
            val model: FoundationViewModel = viewModel(viewModelStoreOwner = container.roleOwner) {
                FoundationViewModel(repositories, current)
            }
            val state by model.state.collectAsStateWithLifecycle()
            RoleGraph(current.role, state, model, onExit = { container.select(null) })
        }
    }
}
