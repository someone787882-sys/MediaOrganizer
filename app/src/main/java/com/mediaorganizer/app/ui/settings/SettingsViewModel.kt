package com.mediaorganizer.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediaorganizer.app.di.AppContainer
import com.mediaorganizer.app.domain.models.AppSettings
import com.mediaorganizer.app.domain.models.FolderMode
import com.mediaorganizer.app.domain.models.MediaFilter
import com.mediaorganizer.app.domain.models.OperationMode
import com.mediaorganizer.app.domain.models.ThemeMode
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val container: AppContainer) : ViewModel() {

    val settings: StateFlow<AppSettings> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    val nextNumber: StateFlow<Int?> = container.repository.state()
        .map { it?.nextNumber }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setAutoResume(value: Boolean) {
        viewModelScope.launch { container.settings.setAutoResume(value) }
    }

    fun setMediaFilter(value: MediaFilter) {
        viewModelScope.launch { container.settings.setMediaFilter(value) }
    }

    fun setOperationMode(value: OperationMode) {
        viewModelScope.launch { container.settings.setOperationMode(value) }
    }

    fun setFolderMode(value: FolderMode) {
        viewModelScope.launch { container.settings.setFolderMode(value) }
    }

    fun setScanExisting(value: Boolean) {
        viewModelScope.launch { container.settings.setScanExisting(value) }
    }

    fun setNotifications(value: Boolean) {
        viewModelScope.launch { container.settings.setNotifications(value) }
    }

    fun setTheme(value: ThemeMode) {
        viewModelScope.launch { container.settings.setTheme(value) }
    }

    /** Saves the starting number and uses it for the next file (taken folder numbers are skipped). */
    fun setStartingNumber(value: Int, onDone: () -> Unit) {
        viewModelScope.launch {
            container.settings.setStartingNumber(value)
            container.organizer.setNextNumber(value)
            onDone()
        }
    }

    fun resetNumbering(onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val start = container.settings.current().startingNumber
            container.organizer.setNextNumber(start)
            onDone(start)
        }
    }

    fun clearHistory(onDone: () -> Unit) {
        viewModelScope.launch {
            container.repository.clearHistory()
            onDone()
        }
    }
}
