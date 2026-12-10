package com.mediaorganizer.app.ui.dashboard

import android.Manifest
import android.content.ActivityNotFoundException
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediaorganizer.app.data.storage.StorageUtils
import com.mediaorganizer.app.di.AppContainer
import com.mediaorganizer.app.domain.models.FolderMode
import com.mediaorganizer.app.domain.models.SourceMode
import com.mediaorganizer.app.ui.components.ActivityRow
import com.mediaorganizer.app.ui.components.AppCard
import com.mediaorganizer.app.ui.components.AppLogo
import com.mediaorganizer.app.ui.components.EmptyState
import com.mediaorganizer.app.ui.components.SectionTitle
import com.mediaorganizer.app.ui.components.StatTile
import com.mediaorganizer.app.ui.components.StatusPill
import com.mediaorganizer.app.ui.theme.AppColors
import com.mediaorganizer.app.utils.Format
import com.mediaorganizer.app.utils.Permissions

@Composable
fun DashboardScreen(container: AppContainer, snackbar: SnackbarHostState, onOpenActivity: () -> Unit) {
    val vm: DashboardViewModel = viewModel { DashboardViewModel(container) }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) { vm.ensureRunning() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    LifecycleResumeEffect(Unit) {
        vm.refresh()
        onPauseOrDispose { }
    }

    val sourcePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.onSourcePicked(uri)
    }
    val destinationPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) vm.onDestinationPicked(uri)
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.start() // monitoring works either way; the notification is just hidden without permission
    }
    val allFilesSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.onReturnedFromAllFilesSettings()
    }

    val openAllFilesSettings: () -> Unit = {
        try {
            allFilesSettings.launch(Permissions.allFilesAccessIntent(context))
        } catch (e: ActivityNotFoundException) {
            runCatching { allFilesSettings.launch(Permissions.allFilesAccessFallbackIntent(context)) }
        }
    }
    val onStart: () -> Unit = {
        if (Permissions.needsNotificationPermission(context)) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            vm.start()
        }
    }

    val settings = ui.settings
    val running = ui.monitor.running
    val canUseDownloads = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    val sourcePath = when (settings.sourceMode) {
        SourceMode.DOWNLOADS -> "Internal storage/Download"
        SourceMode.FOLDER -> settings.sourceUri?.let { StorageUtils.describeTree(android.net.Uri.parse(it)) }
    }
    val destinationPath = settings.destinationUri?.let { StorageUtils.describeTree(android.net.Uri.parse(it)) }

    val statusText = when {
        running -> ui.monitor.detail
        settings.monitoringActive -> "Android stopped monitoring. Tap Start to resume."
        else -> "Monitoring is off. Choose both folders, then tap Start."
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    AppLogo()
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Media Organizer", style = MaterialTheme.typography.titleLarge)
                        Text(
                            "New media, one numbered folder each",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPill(running)
                }
            }

            if (settings.sourceMode == SourceMode.DOWNLOADS && !ui.allFilesAccess) {
                item {
                    Notice(
                        title = "All files access needed",
                        body = "Android only lets apps move other apps' downloads out of the Download folder with this access.",
                        action = "Allow",
                        onAction = openAllFilesSettings,
                    )
                }
            }
            if (!ui.sourceAccessOk) {
                item {
                    Notice("Source folder access lost", "Choose the source folder again to keep organizing.", "Choose") {
                        sourcePicker.launch(null)
                    }
                }
            }
            if (!ui.destinationAccessOk) {
                item {
                    Notice("Destination folder access lost", "Choose the destination folder again.", "Choose") {
                        destinationPicker.launch(null)
                    }
                }
            }

            item { SectionTitle("Folders") }
            item {
                FolderCard(
                    label = "Watch this folder",
                    path = sourcePath,
                    hint = if (canUseDownloads && settings.sourceMode == SourceMode.FOLDER) {
                        "The system picker can't select the Download folder itself. Use “Use Download” for that, or pick any other folder."
                    } else null,
                    primaryLabel = if (sourcePath == null) "Choose" else "Change",
                    onPrimary = { sourcePicker.launch(null) },
                    secondaryLabel = if (canUseDownloads && settings.sourceMode != SourceMode.DOWNLOADS) "Use Download" else null,
                    onSecondary = {
                        vm.useDownloadsFolder()
                        if (!ui.allFilesAccess) openAllFilesSettings()
                    },
                )
            }
            item {
                FolderCard(
                    label = "Organize into",
                    path = destinationPath,
                    hint = if (destinationPath == null) "Create or pick a folder such as QPK. Numbered folders 1, 2, 3… go inside it." else null,
                    primaryLabel = if (destinationPath == null) "Choose" else "Change",
                    onPrimary = { destinationPicker.launch(null) },
                )
            }

            item {
                AppCard {
                    Text("Monitoring", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(statusText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(16.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onStart,
                            enabled = !running,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f).height(52.dp),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Start")
                        }
                        OutlinedButton(
                            onClick = vm::stop,
                            enabled = running || settings.monitoringActive,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.weight(1f).height(52.dp),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop")
                        }
                    }
                }
            }

            if (settings.folderMode == FolderMode.SAME_UNTIL_NEXT) {
                item {
                    val group = ui.state?.currentGroup
                    val upcoming = ui.state?.nextNumber ?: settings.startingNumber
                    AppCard {
                        Text("Current folder", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (group != null) "$group" else "$upcoming",
                                style = MaterialTheme.typography.displaySmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Spacer(Modifier.width(14.dp))
                            Text(
                                if (group != null) "New files are being saved here. Tap Next folder to start folder ${group + 1}."
                                else "The next file will start this folder.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = vm::nextFolder,
                            enabled = group != null,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp),
                        ) {
                            Text("Next folder")
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }

            item { SectionTitle("Statistics") }
            item {
                val state = ui.state
                val images = state?.totalImages ?: 0
                val videos = state?.totalVideos ?: 0
                val next = state?.nextNumber ?: settings.startingNumber
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile("Total organized", "${images + videos}", Modifier.weight(1f))
                        val group = state?.currentGroup
                        if (settings.folderMode == FolderMode.SAME_UNTIL_NEXT && group != null) {
                            StatTile("Current folder", "$group", Modifier.weight(1f), valueColor = MaterialTheme.colorScheme.primary)
                        } else {
                            StatTile("Next folder", "$next", Modifier.weight(1f), valueColor = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        StatTile("Images", "$images", Modifier.weight(1f))
                        StatTile("Videos", "$videos", Modifier.weight(1f))
                    }
                    AppCard {
                        Text("Last processed", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        val lastName = state?.lastFileName
                        if (lastName == null) {
                            Text("Nothing yet", style = MaterialTheme.typography.titleSmall)
                        } else {
                            Text(lastName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val folder = state?.lastFolderNumber?.let { "Folder $it" } ?: ""
                            val time = state?.lastProcessedAt?.let { Format.relative(it) } ?: ""
                            Text(
                                listOf(folder, time).filter { it.isNotEmpty() }.joinToString(", "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item {
                SectionTitle("Recent activity") {
                    TextButton(onClick = onOpenActivity) { Text("View all") }
                }
            }
            if (ui.recent.isEmpty()) {
                item { EmptyState("No files yet", "Organized files will show up here as soon as they arrive.") }
            } else {
                items(ui.recent, key = { it.id }) { entry -> ActivityRow(entry) }
            }
        }
    }
}

@Composable
private fun FolderCard(
    label: String,
    path: String?,
    hint: String?,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: () -> Unit = {},
) {
    AppCard {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        Text(
            path ?: "Not selected",
            style = MaterialTheme.typography.titleMedium,
            color = if (path == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        )
        if (hint != null) {
            Spacer(Modifier.height(8.dp))
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(onClick = onPrimary, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                Text(primaryLabel)
            }
            if (secondaryLabel != null) {
                OutlinedButton(onClick = onSecondary, shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                    Text(secondaryLabel)
                }
            }
        }
    }
}

@Composable
private fun Notice(title: String, body: String, action: String, onAction: () -> Unit) {
    AppCard {
        Row(verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = AppColors.Warning, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onAction) { Text(action) }
        }
    }
}
