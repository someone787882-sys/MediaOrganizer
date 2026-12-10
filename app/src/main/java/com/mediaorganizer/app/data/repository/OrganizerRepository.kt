package com.mediaorganizer.app.data.repository

import com.mediaorganizer.app.data.database.ActivityEntity
import com.mediaorganizer.app.data.database.AppDatabase
import com.mediaorganizer.app.data.database.StateEntity
import com.mediaorganizer.app.domain.models.ActivityFilter
import com.mediaorganizer.app.domain.models.MediaType
import com.mediaorganizer.app.domain.models.OperationStatus
import kotlinx.coroutines.flow.Flow

/** Read-side access for the UI. All writes go through OrganizeFilesUseCase. */
class OrganizerRepository(private val db: AppDatabase) {

    fun recent(limit: Int): Flow<List<ActivityEntity>> = db.activityDao().observeRecent(limit)

    fun history(filter: ActivityFilter): Flow<List<ActivityEntity>> {
        val type = when (filter) {
            ActivityFilter.IMAGES -> MediaType.IMAGE.name
            ActivityFilter.VIDEOS -> MediaType.VIDEO.name
            else -> null
        }
        val status = when (filter) {
            ActivityFilter.SUCCESS -> OperationStatus.SUCCESS.name
            ActivityFilter.FAILED -> OperationStatus.FAILED.name
            else -> null
        }
        return db.activityDao().observeFiltered(type, status, limit = 1000)
    }

    fun state(): Flow<StateEntity?> = db.stateDao().observe()

    suspend fun clearHistory() = db.activityDao().clearHistory()
}
