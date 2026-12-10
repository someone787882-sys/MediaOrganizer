package com.mediaorganizer.app.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ActivityEntity::class, KnownFileEntity::class, StateEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun activityDao(): ActivityDao
    abstract fun knownFileDao(): KnownFileDao
    abstract fun stateDao(): StateDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "media_organizer.db")
                .addMigrations(MIGRATION_1_2)
                .build()

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE activity_log ADD COLUMN destFileRef TEXT")
                db.execSQL("ALTER TABLE activity_log ADD COLUMN folderCreated INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE organizer_state ADD COLUMN currentGroup INTEGER")
            }
        }
    }
}
