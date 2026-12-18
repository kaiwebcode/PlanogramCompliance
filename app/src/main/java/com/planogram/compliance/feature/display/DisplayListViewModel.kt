package com.planogram.compliance.feature.display

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.planogram.compliance.data.room.AppDatabase
import com.planogram.compliance.data.room.DisplayEntity
import com.planogram.compliance.data.room.DisplayRepository
import com.planogram.compliance.data.room.JsonDatabaseSeeder
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DisplayListViewModel(application: Application) : AndroidViewModel(application) {
    private val repository: DisplayRepository

    val displays: StateFlow<List<DisplayEntity>>

    init {
        val database = AppDatabase.getDatabase(application)
        val displayDao = database.displayDao()
        val skuDao = database.skuDao()
        repository = DisplayRepository(displayDao, skuDao)

        viewModelScope.launch {
            JsonDatabaseSeeder.seedFromJsonIfNeeded(application, database)
        }

        displays = repository.allDisplays.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    }
}
