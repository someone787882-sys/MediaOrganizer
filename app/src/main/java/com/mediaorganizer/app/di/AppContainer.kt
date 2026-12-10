package com.mediaorganizer.app.di

import android.content.Context
import com.mediaorganizer.app.data.database.AppDatabase
import com.mediaorganizer.app.data.preferences.SettingsRepository
import com.mediaorganizer.app.data.repository.OrganizerRepository
import com.mediaorganizer.app.domain.models.MonitorStatus
import com.mediaorganizer.app.domain.usecases.OrganizeFilesUseCase
import com.mediaorganizer.app.service.MonitoringController

/** Manual dependency container: one instance per process, owned by the Application. */
class AppContainer(app: Context) {
    val context: Context = app.applicationContext
    val database: AppDatabase = AppDatabase.build(context)
    val settings = SettingsRepository(context)
    val repository = OrganizerRepository(database)
    val organizer = OrganizeFilesUseCase(context, database, settings)
    val status = MonitorStatus()
    val controller = MonitoringController(context, settings, organizer)
}
