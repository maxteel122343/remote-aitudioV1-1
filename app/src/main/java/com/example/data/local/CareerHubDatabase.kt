package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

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
    version = 1,
    exportSchema = false
)
abstract class CareerHubDatabase : RoomDatabase() {
    abstract fun careerHubDao(): CareerHubDao

    companion object {
        @Volatile
        private var INSTANCE: CareerHubDatabase? = null

        fun getInstance(context: Context): CareerHubDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    CareerHubDatabase::class.java,
                    "careerhub_v1.db"
                ).build().also { INSTANCE = it }
            }
        }
    }
}
