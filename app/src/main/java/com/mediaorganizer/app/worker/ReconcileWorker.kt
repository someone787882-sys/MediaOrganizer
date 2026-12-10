package com.mediaorganizer.app.worker

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mediaorganizer.app.MediaOrganizerApp
import com.mediaorganizer.app.domain.usecases.OrganizeFilesUseCase
import com.mediaorganizer.app.service.MonitoringService
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * Safety net that runs about every 15 minutes (Android decides the exact time).
 * If Android killed the monitoring service, this still organizes whatever arrived in the meantime.
 */
class ReconcileWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as MediaOrganizerApp).container
        val settings = container.settings.current()
        if (!settings.monitoringActive) return Result.success()

        if (!container.status.state.value.running && settings.autoResume) {
            // Android 12+ usually refuses to start a foreground service from the background.
            // That's expected; the pass below still catches up.
            runCatching {
                ContextCompat.startForegroundService(applicationContext, Intent(applicationContext, MonitoringService::class.java))
            }
        }

        // A file needs two looks a few seconds apart before it counts as fully downloaded.
        repeat(4) {
            val result = container.organizer.runOnce()
            if (result.waiting == 0) return Result.success()
            delay(OrganizeFilesUseCase.STABLE_MS + 1_000L)
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "media-organizer-reconcile"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<ReconcileWorker>(15, TimeUnit.MINUTES).build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
