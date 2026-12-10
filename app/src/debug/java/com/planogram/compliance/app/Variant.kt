package com.planogram.compliance.app

import com.planogram.compliance.data.mock.FixtureStore
import com.planogram.compliance.domain.model.Role
import com.planogram.compliance.domain.model.Session
import com.planogram.compliance.domain.repository.Repositories

internal object Variant {
    val sessions = Role.entries.map { Session("DEMO-${it.name}", it) }
    @androidx.compose.runtime.Composable
    fun DeviceTools() {
        val context = androidx.compose.ui.platform.LocalContext.current
        androidx.compose.material3.OutlinedButton(onClick = {
            context.startActivity(android.content.Intent(context, com.planogram.compliance.device.DeviceLabActivity::class.java))
        }) { androidx.compose.material3.Text("Camera and GPS feasibility") }
    }

    fun repositories(): Repositories {
        val store = FixtureStore(sessions.single { it.role == Role.MERCHANDISER }, uncertainBefore = true)
        return Repositories(store, store, store, store, store)
    }
}
