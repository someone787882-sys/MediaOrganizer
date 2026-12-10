package com.mediaorganizer.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.mediaorganizer.app.MediaOrganizerApp
import com.mediaorganizer.app.service.MonitoringService
import com.mediaorganizer.app.worker.ReconcileWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Restores monitoring after a reboot or an app update (both are allowed to start a foreground service). */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        val app = context.applicationContext as MediaOrganizerApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.container.settings.current()
                if (!settings.monitoringActive) return@launch
                if (settings.autoResume) {
                    runCatching {
                        ContextCompat.startForegroundService(app, Intent(app, MonitoringService::class.java))
                    }
                    ReconcileWorker.schedule(app)
                } else {
                    app.container.settings.setMonitoringActive(false)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
