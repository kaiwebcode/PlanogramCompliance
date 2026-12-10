package com.planogram.compliance

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.planogram.compliance.analysis.ComplianceApp
import com.planogram.compliance.ui.theme.PlanogramComplianceTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PlanogramComplianceTheme { ComplianceApp() }
        }
    }
}
