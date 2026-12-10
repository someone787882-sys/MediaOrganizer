package com.mediaorganizer.app.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import com.mediaorganizer.app.data.preferences.SettingsRepository
import com.mediaorganizer.app.data.storage.StorageUtils
import com.mediaorganizer.app.domain.models.AppSettings
import com.mediaorganizer.app.domain.models.SourceMode
import com.mediaorganizer.app.domain.usecases.OrganizeFilesUseCase
import com.mediaorganizer.app.worker.ReconcileWorker

/** Starts and stops monitoring. Returns a user-facing error message, or null on success. */
class MonitoringController(
    private val context: Context,
    private val settings: SettingsRepository,
    private val organizer: OrganizeFilesUseCase,
) {
    fun validate(s: AppSettings): String? {
        when (s.sourceMode) {
            SourceMode.FOLDER -> {
                val uri = s.sourceUri ?: return "Choose a source folder first"
                if (!StorageUtils.hasPersistedAccess(context, Uri.parse(uri))) {
                    return "Access to the source folder was lost. Choose it again."
                }
            }
            SourceMode.DOWNLOADS -> if (!StorageUtils.hasAllFilesAccess()) {
                return "Allow “All files access” to monitor the Download folder"
            }
        }
        val dest = s.destinationUri ?: return "Choose a destination folder first"
        if (!StorageUtils.hasPersistedAccess(context, Uri.parse(dest))) {
            return "Access to the destination folder was lost. Choose it again."
        }
        if (s.sourceMode == SourceMode.FOLDER && StorageUtils.sameTree(s.sourceUri, dest)) {
            return "Source and destination must be different folders"
        }
        return null
    }

    /**
     * @param userInitiated true when the user taps Start (or changes folders while monitoring).
     * Only then is the "existing files" snapshot taken; automatic restarts must not hide files
     * that arrived while the app wasn't running.
     */
    suspend fun start(userInitiated: Boolean): String? {
        val current = settings.current()
        validate(current)?.let { return it }
        if (userInitiated && !current.scanExistingOnStart) organizer.snapshotBaseline()
        settings.setMonitoringActive(true)
        return try {
            ContextCompat.startForegroundService(context, Intent(context, MonitoringService::class.java))
            ReconcileWorker.schedule(context)
            null
        } catch (e: Exception) {
            ReconcileWorker.schedule(context)
            "Android didn't allow monitoring to start right now. Open the app and tap Start."
        }
    }

    suspend fun stop() {
        settings.setMonitoringActive(false)
        context.stopService(Intent(context, MonitoringService::class.java))
        ReconcileWorker.cancel(context)
    }
}
