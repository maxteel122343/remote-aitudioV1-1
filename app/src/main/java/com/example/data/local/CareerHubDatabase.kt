package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CandidateProfileEntity::class,
        SavedJobEntity::class,
        SavedSearchEntity::class,
        ApplicationEntity::class,
        ResumeDocumentEntity::class,
        ResumeVersionEntity::class,
        InterviewSessionEntity::class,
        AppNotificationEntity::class,
        JobFeedbackEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class CareerHubDatabase : RoomDatabase() {
    abstract fun careerHubDao(): CareerHubDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE resume_documents ADD COLUMN storagePath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE resume_documents ADD COLUMN fileSizeBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE resume_documents ADD COLUMN consentGranted INTEGER NOT NULL DEFAULT 0")
            }
        }

        @Volatile
        private var INSTANCE: CareerHubDatabase? = null

        fun getInstance(context: Context): CareerHubDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CareerHubDatabase::class.java,
                    "careerhub_v1.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
