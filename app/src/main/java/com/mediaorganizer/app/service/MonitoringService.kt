package com.mediaorganizer.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.FileObserver
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mediaorganizer.app.MediaOrganizerApp
import com.mediaorganizer.app.R
import com.mediaorganizer.app.data.storage.SafMediaSource
import com.mediaorganizer.app.data.storage.StorageUtils
import com.mediaorganizer.app.domain.models.FolderMode
import com.mediaorganizer.app.domain.models.MonitorState
import com.mediaorganizer.app.domain.models.SourceMode
import com.mediaorganizer.app.domain.usecases.OrganizeFilesUseCase
import com.mediaorganizer.app.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Event-driven monitoring. Nothing polls in a tight loop:
 *  - MediaStore observer: fires when any image/video is added or changed on shared storage.
 *  - Folder observer: an open SAF children cursor (FOLDER mode) or a FileObserver (Download mode).
 *  - A follow-up check only while files are still downloading, plus a 2-minute safety net.
 * Bursts of events are coalesced, and all work runs through the organizer's single Mutex.
 */
class MonitoringService : Service() {

    private data class WatchKey(val mode: SourceMode, val uri: String?)

    private val container by lazy { (application as MediaOrganizerApp).container }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val triggers = Channel<Unit>(Channel.CONFLATED)
    private val mainHandler = Handler(Looper.getMainLooper())

    private var followUp: Job? = null
    private var mediaObserver: ContentObserver? = null
    private var folderCursor: Cursor? = null
    private var folderObserver: ContentObserver? = null
    private var fileObserver: FileObserver? = null
    private var sourceLabel = "your folder"
    private var lastDetail = "Starting…"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!goForeground(buildNotification("Starting…"))) {
            stopSelf()
            return
        }
        container.status.update(MonitorState(running = true, detail = "Starting…"))
        registerMediaStoreObserver()
        scope.launch { processLoop() }
        scope.launch { safetyNet() }
        scope.launch {
            container.settings.settings
                .map { WatchKey(it.sourceMode, it.sourceUri) }
                .distinctUntilChanged()
                .collect { key ->
                    withContext(Dispatchers.Main) { attachSourceWatcher(key) }
                    trigger()
                }
        }
        scope.launch {
            container.settings.settings
                .map { it.monitoringActive }
                .distinctUntilChanged()
                .collect { active -> if (!active) stopSelf() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            scope.launch { container.controller.stop() }
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_NEXT_FOLDER) {
            scope.launch {
                container.organizer.startNewFolder()
                refreshNotification()
            }
            return START_STICKY
        }
        trigger()
        return START_STICKY
    }

    override fun onDestroy() {
        detachSourceWatcher()
        mediaObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        mediaObserver = null
        scope.cancel()
        container.status.update(MonitorState(running = false, detail = "Not running"))
        super.onDestroy()
    }

    private fun trigger() {
        triggers.trySend(Unit)
    }

    private suspend fun processLoop() {
        while (true) {
            triggers.receive()
            delay(DEBOUNCE_MS) // let a burst of events settle into one scan
            val result = try {
                container.organizer.runOnce()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                OrganizeFilesUseCase.ScanResult(problem = "Unexpected error: ${e.message}", nextCheckDelayMs = 60_000L)
            }
            publish(result)
            followUp?.cancel()
            result.nextCheckDelayMs?.let { wait ->
                followUp = scope.launch {
                    delay(wait)
                    trigger()
                }
            }
        }
    }

    private suspend fun safetyNet() {
        while (true) {
            delay(SAFETY_NET_MS)
            trigger()
        }
    }

    private suspend fun publish(result: OrganizeFilesUseCase.ScanResult) {
        val detail = result.problem ?: when {
            result.waiting == 1 -> "Waiting for 1 file to finish downloading"
            result.waiting > 1 -> "Waiting for ${result.waiting} files to finish downloading"
            else -> "Watching $sourceLabel"
        }
        lastDetail = detail
        container.status.update(MonitorState(running = true, detail = detail))
        refreshNotification()

        val settings = container.settings.current()
        val failure = result.lastFailure
        if (settings.notificationsEnabled && result.failed > 0 && failure != null) {
            notifyIfAllowed(FAILURE_NOTIFICATION_ID, buildFailureNotification(failure))
        }
    }

    private suspend fun refreshNotification() {
        val settings = container.settings.current()
        val grouping = settings.folderMode == FolderMode.SAME_UNTIL_NEXT
        val text = if (settings.notificationsEnabled) {
            val state = container.database.stateDao().get()
            val parts = mutableListOf(lastDetail)
            if (grouping) {
                val group = state?.currentGroup
                parts += if (group != null) "Saving into folder $group" else "Next file starts a new folder"
            } else {
                val lastName = state?.lastFileName
                if (lastName != null) parts += "Last: $lastName in folder ${state?.lastFolderNumber}"
            }
            parts.joinToString(". ")
        } else {
            "Monitoring is on"
        }
        notifyIfAllowed(NOTIFICATION_ID, buildNotification(text, showNextFolder = grouping))
    }

    // ---- Watchers ---------------------------------------------------------------------------

    private fun registerMediaStoreObserver() {
        val observer = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) = trigger()
            override fun onChange(selfChange: Boolean, uri: Uri?) = trigger()
        }
        runCatching {
            contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
            contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
            mediaObserver = observer
        }
    }

    private fun attachSourceWatcher(key: WatchKey) {
        detachSourceWatcher()
        when (key.mode) {
            SourceMode.FOLDER -> {
                val uri = key.uri?.let(Uri::parse) ?: return
                val source = runCatching { SafMediaSource(this, uri) }.getOrNull() ?: return
                sourceLabel = source.displayLocation
                // While this cursor stays open, the storage provider watches the directory and
                // notifies the cursor about every change in it.
                val cursor = runCatching {
                    contentResolver.query(
                        source.childrenUri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null
                    )
                }.getOrNull() ?: return
                val observer = object : ContentObserver(mainHandler) {
                    override fun onChange(selfChange: Boolean) = trigger()
                }
                cursor.registerContentObserver(observer)
                folderCursor = cursor
                folderObserver = observer
            }
            SourceMode.DOWNLOADS -> {
                val dir = StorageUtils.downloadsDir()
                sourceLabel = "Internal storage/${dir.name}"
                val mask = FileObserver.CLOSE_WRITE or FileObserver.MOVED_TO or FileObserver.CREATE
                fileObserver = object : FileObserver(dir, mask) {
                    override fun onEvent(event: Int, path: String?) = trigger()
                }.also { it.startWatching() }
            }
        }
    }

    private fun detachSourceWatcher() {
        val cursor = folderCursor
        val observer = folderObserver
        if (cursor != null && observer != null) runCatching { cursor.unregisterContentObserver(observer) }
        runCatching { cursor?.close() }
        folderCursor = null
        folderObserver = null
        fileObserver?.stopWatching()
        fileObserver = null
    }

    // ---- Notifications ----------------------------------------------------------------------

    private fun goForeground(notification: Notification): Boolean = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        true
    } catch (e: Exception) {
        false
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun buildNotification(text: String, showNextFolder: Boolean = false): Notification {
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, MonitoringService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, MediaOrganizerApp.CHANNEL_MONITOR)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Media Organizer is monitoring")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(openAppIntent())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (showNextFolder) {
            val next = PendingIntent.getService(
                this, 2,
                Intent(this, MonitoringService::class.java).setAction(ACTION_NEXT_FOLDER),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            builder.addAction(0, "Next folder", next)
        }
        builder.addAction(0, "Stop", stop)
        return builder.build()
    }

    private fun buildFailureNotification(text: String): Notification =
        NotificationCompat.Builder(this, MediaOrganizerApp.CHANNEL_EVENTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("A file couldn't be organized")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$text\nThe original was left untouched."))
            .setAutoCancel(true)
            .setContentIntent(openAppIntent())
            .build()

    private fun notifyIfAllowed(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        getSystemService(NotificationManager::class.java).notify(id, notification)
    }

    companion object {
        const val ACTION_STOP = "com.mediaorganizer.app.action.STOP"
        const val ACTION_NEXT_FOLDER = "com.mediaorganizer.app.action.NEXT_FOLDER"
        private const val NOTIFICATION_ID = 1001
        private const val FAILURE_NOTIFICATION_ID = 1002
        private const val DEBOUNCE_MS = 800L
        private const val SAFETY_NET_MS = 120_000L
    }
}
