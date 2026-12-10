package com.mediaorganizer.app.ui.dashboard

import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mediaorganizer.app.data.database.ActivityEntity
import com.mediaorganizer.app.data.database.StateEntity
import com.mediaorganizer.app.data.storage.StorageUtils
import com.mediaorganizer.app.di.AppContainer
import com.mediaorganizer.app.domain.models.AppSettings
import com.mediaorganizer.app.domain.models.MonitorState
import com.mediaorganizer.app.domain.models.SourceMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DashboardUiState(
    val settings: AppSettings = AppSettings(),
    val state: StateEntity? = null,
    val recent: List<ActivityEntity> = emptyList(),
    val monitor: MonitorState = MonitorState(),
    val allFilesAccess: Boolean = false,
    val sourceAccessOk: Boolean = true,
    val destinationAccessOk: Boolean = true,
)

class DashboardViewModel(private val container: AppContainer) : ViewModel() {

    private val context = container.context
    private val refreshTick = MutableStateFlow(0)
    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val ui: StateFlow<DashboardUiState> = combine(
        container.settings.settings,
        container.repository.state(),
        container.repository.recent(5),
        container.status.state,
        refreshTick,
    ) { settings, state, recent, monitor, _ ->
        DashboardUiState(
            settings = settings,
            state = state,
            recent = recent,
            monitor = monitor,
            allFilesAccess = StorageUtils.hasAllFilesAccess(),
            sourceAccessOk = settings.sourceMode != SourceMode.FOLDER ||
                settings.sourceUri?.let { StorageUtils.hasPersistedAccess(context, Uri.parse(it)) } ?: true,
            destinationAccessOk = settings.destinationUri?.let { StorageUtils.hasPersistedAccess(context, Uri.parse(it)) } ?: true,
        )
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    /** Re-check permissions (called whenever the screen resumes). */
    fun refresh() {
        refreshTick.update { it + 1 }
    }

    fun onSourcePicked(uri: Uri) {
        viewModelScope.launch {
            val before = container.settings.current()
            if (StorageUtils.sameTree(uri.toString(), before.destinationUri)) {
                _messages.emit("Source and destination must be different folders")
                return@launch
            }
            if (!takePermission(uri)) return@launch
            container.settings.setSourceFolder(uri.toString())
            releaseIfUnused(before.sourceUri)
            refresh()
            restartIfActive()
        }
    }

    fun onDestinationPicked(uri: Uri) {
        viewModelScope.launch {
            val before = container.settings.current()
            if (before.sourceMode == SourceMode.FOLDER && StorageUtils.sameTree(uri.toString(), before.sourceUri)) {
                _messages.emit("Source and destination must be different folders")
                return@launch
            }
            if (!takePermission(uri)) return@launch
            container.settings.setDestination(uri.toString())
            releaseIfUnused(before.destinationUri)
            refresh()
            restartIfActive()
        }
    }

    fun useDownloadsFolder() {
        viewModelScope.launch {
            container.settings.useDownloadsSource()
            refresh()
            if (StorageUtils.hasAllFilesAccess()) restartIfActive()
        }
    }

    fun onReturnedFromAllFilesSettings() {
        viewModelScope.launch {
            refresh()
            val s = container.settings.current()
            if (s.sourceMode == SourceMode.DOWNLOADS && StorageUtils.hasAllFilesAccess()) restartIfActive()
        }
    }

    fun start() {
        viewModelScope.launch {
            val error = container.controller.start(userInitiated = true)
            _messages.emit(error ?: "Monitoring started")
        }
    }

    fun stop() {
        viewModelScope.launch {
            container.controller.stop()
            _messages.emit("Monitoring stopped")
        }
    }

    /** Files that arrive from now on go into a new numbered folder. */
    fun nextFolder() {
        viewModelScope.launch {
            container.organizer.startNewFolder()
            _messages.emit("New files will go into a new folder")
        }
    }

    /** On app launch: bring monitoring back if Android stopped it. */
    fun ensureRunning() {
        viewModelScope.launch {
            val s = container.settings.current()
            if (!s.monitoringActive || container.status.state.value.running) return@launch
            if (s.autoResume) {
                container.controller.start(userInitiated = false)?.let { _messages.emit(it) }
            } else {
                container.settings.setMonitoringActive(false)
            }
        }
    }

    private suspend fun restartIfActive() {
        if (!container.settings.current().monitoringActive) return
        container.controller.start(userInitiated = true)?.let { _messages.emit(it) }
    }

    private suspend fun takePermission(uri: Uri): Boolean = try {
        context.contentResolver.takePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        )
        true
    } catch (e: SecurityException) {
        _messages.emit("Couldn't keep access to that folder. Choose it again.")
        false
    }

    private suspend fun releaseIfUnused(uri: String?) {
        if (uri == null) return
        val s = container.settings.current()
        if (uri == s.sourceUri || uri == s.destinationUri) return
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }
}
