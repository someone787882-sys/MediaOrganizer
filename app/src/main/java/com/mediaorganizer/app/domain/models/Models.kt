package com.mediaorganizer.app.domain.models

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class MediaType { IMAGE, VIDEO }

enum class MediaFilter { IMAGES, VIDEOS, BOTH }

enum class OperationMode { MOVE, COPY }

/** FOLDER = a folder picked with the system picker (SAF). DOWNLOADS = the Download root via "All files access". */
enum class SourceMode { FOLDER, DOWNLOADS }

enum class ThemeMode { DARK, LIGHT }

/** ONE_PER_FILE: every file gets its own folder. SAME_UNTIL_NEXT: files collect in one folder until "Next folder" is tapped. */
enum class FolderMode { ONE_PER_FILE, SAME_UNTIL_NEXT }

enum class OperationStatus { IN_PROGRESS, SUCCESS, FAILED }

enum class ActivityFilter { ALL, IMAGES, VIDEOS, SUCCESS, FAILED }

data class AppSettings(
    val sourceMode: SourceMode = SourceMode.FOLDER,
    val sourceUri: String? = null,
    val destinationUri: String? = null,
    /** The user pressed Start and hasn't pressed Stop. */
    val monitoringActive: Boolean = false,
    /** "Automatic monitoring": bring monitoring back after reboots, updates and process death. */
    val autoResume: Boolean = true,
    val mediaFilter: MediaFilter = MediaFilter.BOTH,
    val startingNumber: Int = 1,
    val notificationsEnabled: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val operationMode: OperationMode = OperationMode.MOVE,
    val scanExistingOnStart: Boolean = false,
    val folderMode: FolderMode = FolderMode.SAME_UNTIL_NEXT,
)

data class MonitorState(val running: Boolean = false, val detail: String = "Not running")

/** Live state of the monitoring service, shared with the UI (same process). */
class MonitorStatus {
    private val _state = MutableStateFlow(MonitorState())
    val state: StateFlow<MonitorState> = _state.asStateFlow()
    fun update(value: MonitorState) {
        _state.value = value
    }
}

object MediaTypes {
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic")
    private val VIDEO_EXTENSIONS = setOf("mp4", "mkv", "mov", "avi", "webm", "3gp")

    /** Returns null for unsupported or temporary files (".pending-…", browser temp files, ".crdownload", …). */
    fun classify(fileName: String): MediaType? {
        if (fileName.startsWith(".")) return null
        return when (fileName.substringAfterLast('.', missingDelimiterValue = "").lowercase()) {
            in IMAGE_EXTENSIONS -> MediaType.IMAGE
            in VIDEO_EXTENSIONS -> MediaType.VIDEO
            else -> null
        }
    }

    fun accepts(filter: MediaFilter, type: MediaType): Boolean = when (filter) {
        MediaFilter.BOTH -> true
        MediaFilter.IMAGES -> type == MediaType.IMAGE
        MediaFilter.VIDEOS -> type == MediaType.VIDEO
    }
}
