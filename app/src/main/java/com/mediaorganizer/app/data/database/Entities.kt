package com.mediaorganizer.app.data.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.mediaorganizer.app.domain.models.MediaType
import com.mediaorganizer.app.domain.models.OperationMode
import com.mediaorganizer.app.domain.models.OperationStatus

/**
 * One row per operation. Rows are written as IN_PROGRESS before any file is touched and act as a
 * journal: if the process dies mid-operation, the next run finishes or rolls back the operation.
 */
@Entity(tableName = "activity_log", indices = [Index(value = ["timestamp"]), Index(value = ["status"])])
data class ActivityEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val mediaType: MediaType,
    val sourceLocation: String,
    val destinationLocation: String,
    val folderNumber: Int?,
    val timestamp: Long,
    val status: OperationStatus,
    val operation: OperationMode,
    val sizeBytes: Long,
    val message: String? = null,
    val fingerprint: String,
    val sourceRef: String,
    val destFolderRef: String?,
)

/** Files that must not be processed: the snapshot taken at Start, and files already copied (COPY mode). */
@Entity(tableName = "known_files")
data class KnownFileEntity(
    @PrimaryKey val fingerprint: String,
    val reason: String,
    val createdAt: Long,
) {
    companion object {
        const val BASELINE = "BASELINE"
        const val PROCESSED = "PROCESSED"
    }
}

/** Single-row table: numbering and lifetime statistics (kept when the history is cleared). */
@Entity(tableName = "organizer_state")
data class StateEntity(
    @PrimaryKey val id: Int = 0,
    val nextNumber: Int = 1,
    val totalImages: Int = 0,
    val totalVideos: Int = 0,
    val lastFileName: String? = null,
    val lastFolderNumber: Int? = null,
    val lastProcessedAt: Long? = null,
)
