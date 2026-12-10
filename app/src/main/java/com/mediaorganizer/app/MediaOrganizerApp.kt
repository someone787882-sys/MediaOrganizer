package com.mediaorganizer.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.mediaorganizer.app.di.AppContainer

class MediaOrganizerApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_MONITOR, "Monitoring", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shown while Media Organizer is watching your folder"
                setShowBadge(false)
            }
        )
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_EVENTS, "Problems", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Files that couldn't be organized"
            }
        )
    }

    companion object {
        const val CHANNEL_MONITOR = "monitoring"
        const val CHANNEL_EVENTS = "events"
    }
}
