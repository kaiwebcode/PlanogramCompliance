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
        Log.d("MainActivity", "MainActivity created with DISPLAY_ID=$displayId, STORE=$store")

        if (!displayId.isNullOrEmpty() && !store.isNullOrEmpty()) {
            viewModel.loadDynamicDisplay(displayId, store)
        } else {
            viewModel.loadDynamicDisplay("ACG972", "S507")
        }

        setContent {
            PlanogramComplianceTheme { ComplianceApp(viewModel) }
        }
    }
}
