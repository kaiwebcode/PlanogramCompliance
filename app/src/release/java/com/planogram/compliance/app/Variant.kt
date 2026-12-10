package com.planogram.compliance.app

import com.planogram.compliance.domain.model.Session
import com.planogram.compliance.domain.repository.Repositories

internal object Variant {
    @androidx.compose.runtime.Composable
    fun DeviceTools() = Unit

    val sessions: List<Session> = emptyList()
    fun repositories(): Repositories? = null
}
