package com.mediaorganizer.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mediaorganizer.app.domain.models.AppSettings
import com.mediaorganizer.app.domain.models.FolderMode
import com.mediaorganizer.app.domain.models.MediaFilter
import com.mediaorganizer.app.domain.models.OperationMode
import com.mediaorganizer.app.domain.models.SourceMode
import com.mediaorganizer.app.domain.models.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {

    private object Keys {
        val SOURCE_MODE = stringPreferencesKey("source_mode")
        val SOURCE_URI = stringPreferencesKey("source_uri")
        val DEST_URI = stringPreferencesKey("dest_uri")
        val MONITORING_ACTIVE = booleanPreferencesKey("monitoring_active")
        val AUTO_RESUME = booleanPreferencesKey("auto_resume")
        val MEDIA_FILTER = stringPreferencesKey("media_filter")
        val START_NUMBER = intPreferencesKey("start_number")
        val NOTIFICATIONS = booleanPreferencesKey("notifications")
        val THEME = stringPreferencesKey("theme")
        val OPERATION = stringPreferencesKey("operation")
        val SCAN_EXISTING = booleanPreferencesKey("scan_existing")
        val FOLDER_MODE = stringPreferencesKey("folder_mode")
    }

    val settings: Flow<AppSettings> = context.dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            AppSettings(
                sourceMode = p[Keys.SOURCE_MODE].toEnum(SourceMode.FOLDER),
                sourceUri = p[Keys.SOURCE_URI],
                destinationUri = p[Keys.DEST_URI],
                monitoringActive = p[Keys.MONITORING_ACTIVE] ?: false,
                autoResume = p[Keys.AUTO_RESUME] ?: true,
                mediaFilter = p[Keys.MEDIA_FILTER].toEnum(MediaFilter.BOTH),
                startingNumber = p[Keys.START_NUMBER] ?: 1,
                notificationsEnabled = p[Keys.NOTIFICATIONS] ?: true,
                themeMode = p[Keys.THEME].toEnum(ThemeMode.DARK),
                operationMode = p[Keys.OPERATION].toEnum(OperationMode.MOVE),
                scanExistingOnStart = p[Keys.SCAN_EXISTING] ?: false,
                folderMode = p[Keys.FOLDER_MODE].toEnum(FolderMode.SAME_UNTIL_NEXT),
            )
        }
        .distinctUntilChanged()

    suspend fun current(): AppSettings = settings.first()

    suspend fun setSourceFolder(uri: String) = edit {
        it[Keys.SOURCE_MODE] = SourceMode.FOLDER.name
        it[Keys.SOURCE_URI] = uri
    }

    suspend fun useDownloadsSource() = edit { it[Keys.SOURCE_MODE] = SourceMode.DOWNLOADS.name }
    suspend fun setDestination(uri: String) = edit { it[Keys.DEST_URI] = uri }
    suspend fun setMonitoringActive(value: Boolean) = edit { it[Keys.MONITORING_ACTIVE] = value }
    suspend fun setAutoResume(value: Boolean) = edit { it[Keys.AUTO_RESUME] = value }
    suspend fun setMediaFilter(value: MediaFilter) = edit { it[Keys.MEDIA_FILTER] = value.name }
    suspend fun setStartingNumber(value: Int) = edit { it[Keys.START_NUMBER] = value }
    suspend fun setNotifications(value: Boolean) = edit { it[Keys.NOTIFICATIONS] = value }
    suspend fun setTheme(value: ThemeMode) = edit { it[Keys.THEME] = value.name }
    suspend fun setOperationMode(value: OperationMode) = edit { it[Keys.OPERATION] = value.name }
    suspend fun setScanExisting(value: Boolean) = edit { it[Keys.SCAN_EXISTING] = value }
    suspend fun setFolderMode(value: FolderMode) = edit { it[Keys.FOLDER_MODE] = value.name }

    private suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.dataStore.edit { block(it) }
    }
}

private inline fun <reified T : Enum<T>> String?.toEnum(default: T): T =
    if (this == null) default else enumValues<T>().firstOrNull { it.name == this } ?: default
