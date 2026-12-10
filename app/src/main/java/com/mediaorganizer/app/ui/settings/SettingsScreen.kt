package com.mediaorganizer.app.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediaorganizer.app.di.AppContainer
import com.mediaorganizer.app.domain.models.FolderMode
import com.mediaorganizer.app.domain.models.MediaFilter
import com.mediaorganizer.app.domain.models.OperationMode
import com.mediaorganizer.app.domain.models.ThemeMode
import com.mediaorganizer.app.ui.components.AppCard
import com.mediaorganizer.app.ui.theme.AppColors
import com.mediaorganizer.app.utils.Permissions
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(container: AppContainer, snackbar: SnackbarHostState) {
    val vm: SettingsViewModel = viewModel { SettingsViewModel(container) }
    val s by vm.settings.collectAsStateWithLifecycle()
    val next by vm.nextNumber.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showNumberDialog by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var batteryUnrestricted by remember { mutableStateOf(Permissions.isIgnoringBatteryOptimizations(context)) }

    LifecycleResumeEffect(Unit) {
        batteryUnrestricted = Permissions.isIgnoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }

    fun toast(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item { Text("Settings", style = MaterialTheme.typography.headlineSmall) }

            item {
                SettingsGroup("Monitoring") {
                    SwitchRow(
                        title = "Automatic monitoring",
                        subtitle = "Resume monitoring after a restart, an app update, or if Android stops it",
                        checked = s.autoResume,
                        onChange = vm::setAutoResume,
                    )
                    Divider()
                    ChoiceRow(
                        title = "Files to organize",
                        options = listOf("Images" to MediaFilter.IMAGES, "Videos" to MediaFilter.VIDEOS, "Both" to MediaFilter.BOTH),
                        selected = s.mediaFilter,
                        onSelect = vm::setMediaFilter,
                    )
                    Divider()
                    SwitchRow(
                        title = "Include files already in the folder",
                        subtitle = "When off, only files that arrive after you tap Start are organized",
                        checked = s.scanExistingOnStart,
                        onChange = vm::setScanExisting,
                    )
                }
            }

            item {
                SettingsGroup("File handling") {
                    ChoiceRow(
                        title = "Action",
                        options = listOf("Move" to OperationMode.MOVE, "Copy" to OperationMode.COPY),
                        selected = s.operationMode,
                        onSelect = vm::setOperationMode,
                    )
                    Text(
                        if (s.operationMode == OperationMode.MOVE) {
                            "The original is deleted only after the copy is verified."
                        } else {
                            "Originals stay in place. Each file is copied once."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
            }

            item {
                SettingsGroup("Folders") {
                    ChoiceRow(
                        title = "How files are grouped",
                        options = listOf("Until Next folder" to FolderMode.SAME_UNTIL_NEXT, "One per file" to FolderMode.ONE_PER_FILE),
                        selected = s.folderMode,
                        onSelect = vm::setFolderMode,
                    )
                    Text(
                        if (s.folderMode == FolderMode.SAME_UNTIL_NEXT) {
                            "Files collect in one folder. Tap Next folder on the home screen or in the notification to start the next number."
                        } else {
                            "Every file gets its own numbered folder."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 6.dp),
                    )
                }
            }

            item {
                SettingsGroup("Numbering") {
                    ActionRow(
                        title = "Starting folder number",
                        subtitle = "Next file goes to folder ${next ?: s.startingNumber}",
                        value = s.startingNumber.toString(),
                        onClick = { showNumberDialog = true },
                    )
                    Divider()
                    ActionRow(
                        title = "Reset numbering",
                        subtitle = "Start again from ${s.startingNumber}. Existing folders are never overwritten.",
                        destructive = true,
                        onClick = { confirmReset = true },
                    )
                }
            }

            item {
                SettingsGroup("Notifications and appearance") {
                    SwitchRow(
                        title = "Notifications",
                        subtitle = "Show the last organized file and alert when a file fails",
                        checked = s.notificationsEnabled,
                        onChange = vm::setNotifications,
                    )
                    Divider()
                    ChoiceRow(
                        title = "Theme",
                        options = listOf("Dark" to ThemeMode.DARK, "Light" to ThemeMode.LIGHT),
                        selected = s.themeMode,
                        onSelect = vm::setTheme,
                    )
                }
            }

            item {
                SettingsGroup("Background reliability") {
                    ActionRow(
                        title = "Battery optimization",
                        subtitle = if (batteryUnrestricted) "Unrestricted. Android is less likely to stop monitoring."
                        else "Restricted. Android may stop monitoring to save battery.",
                        value = if (batteryUnrestricted) "OK" else "Fix",
                        onClick = { Permissions.openBatteryOptimizationSettings(context) },
                    )
                }
            }

            item {
                SettingsGroup("Data") {
                    ActionRow(
                        title = "Clear activity history",
                        subtitle = "Statistics and numbering are kept",
                        destructive = true,
                        onClick = { confirmClear = true },
                    )
                }
            }

            item {
                AppCard {
                    Text("How monitoring works", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Media Organizer reacts to new files right away while its notification is showing. " +
                            "If Android or your phone's battery manager stops it, a background check still runs " +
                            "about every 15 minutes and catches up. Files that are still downloading are left alone " +
                            "until their size stops changing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showNumberDialog) {
        NumberDialog(
            initial = s.startingNumber,
            onDismiss = { showNumberDialog = false },
            onConfirm = { value ->
                showNumberDialog = false
                vm.setStartingNumber(value) { toast("Next file goes to folder $value or the next free number") }
            },
        )
    }
    if (confirmReset) {
        ConfirmDialog(
            title = "Reset numbering?",
            text = "The next file will go to folder ${s.startingNumber}, or the next free number. No existing folder is changed.",
            confirmLabel = "Reset",
            onConfirm = {
                confirmReset = false
                vm.resetNumbering { start -> toast("Numbering reset to $start") }
            },
            onDismiss = { confirmReset = false },
        )
    }
    if (confirmClear) {
        ConfirmDialog(
            title = "Clear activity history?",
            text = "This removes the log only. Your files, statistics and numbering stay as they are.",
            confirmLabel = "Clear",
            onConfirm = {
                confirmClear = false
                vm.clearHistory { toast("Activity history cleared") }
            },
            onDismiss = { confirmClear = false },
        )
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp),
        )
        AppCard(content = content)
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceRow(title: String, options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(10.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { index, option ->
                SegmentedButton(
                    selected = option.second == selected,
                    onClick = { onSelect(option.second) },
                    shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                ) {
                    Text(option.first)
                }
            }
        }
    }
}

@Composable
private fun ActionRow(
    title: String,
    subtitle: String,
    value: String? = null,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (destructive) AppColors.Error else MaterialTheme.colorScheme.onSurface,
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (value != null) {
            Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun NumberDialog(initial: Int, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var text by remember { mutableStateOf(initial.toString()) }
    val value = text.toIntOrNull()
    val valid = value != null && value in 1..999_999
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Starting folder number") },
        text = {
            Column {
                Text("The next file goes to this folder number, or the next free one. Existing folders are never overwritten.")
                Spacer(Modifier.height(14.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { input -> text = input.filter { it.isDigit() }.take(6) },
                    singleLine = true,
                    isError = !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { if (value != null) onConfirm(value) }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ConfirmDialog(title: String, text: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = AppColors.Error) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
