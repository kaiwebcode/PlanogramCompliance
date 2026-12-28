package com.planogram.compliance

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.planogram.compliance.analysis.ComplianceApp
import com.planogram.compliance.analysis.ComplianceViewModel
import com.planogram.compliance.ui.theme.PlanogramComplianceTheme

class MainActivity : ComponentActivity() {
    private val viewModel: ComplianceViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val displayId = intent.getStringExtra("DISPLAY_ID")
        val store = intent.getStringExtra("STORE")
        val displayIndex = if (intent.hasExtra("DISPLAY_INDEX")) intent.getIntExtra("DISPLAY_INDEX", -1).takeIf { it > 0 } else null
        val totalDisplays = if (intent.hasExtra("TOTAL_DISPLAYS")) intent.getIntExtra("TOTAL_DISPLAYS", 114).takeIf { it > 0 } else null
        Log.d("MainActivity", "MainActivity created with DISPLAY_ID=$displayId, STORE=$store, DISPLAY_INDEX=$displayIndex, TOTAL_DISPLAYS=$totalDisplays")

        if (!displayId.isNullOrEmpty() && !store.isNullOrEmpty()) {
            viewModel.loadDynamicDisplay(displayId, store, displayIndex, totalDisplays)
        } else {
            viewModel.loadDynamicDisplay("ACG972", "S507", 1, 114)
        }

        setContent {
            PlanogramComplianceTheme { ComplianceApp(viewModel) }
        }
    }
}
