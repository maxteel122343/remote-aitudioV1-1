package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CareerHubDao {
    // Candidate Profile
    @Query("SELECT * FROM candidate_profile WHERE id = 'local_candidate' LIMIT 1")
    fun observeProfile(): Flow<CandidateProfileEntity?>

    @Query("SELECT * FROM candidate_profile WHERE id = 'local_candidate' LIMIT 1")
    suspend fun getProfileOnce(): CandidateProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: CandidateProfileEntity)

    @Query("DELETE FROM candidate_profile")
    suspend fun deleteProfile()

    // Saved Jobs
    @Query("SELECT * FROM saved_jobs ORDER BY savedAtMillis DESC")
    fun observeSavedJobs(): Flow<List<SavedJobEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSavedJob(job: SavedJobEntity)

    @Query("DELETE FROM saved_jobs WHERE jobId = :jobId")
    suspend fun deleteSavedJob(jobId: String)

    @Query("DELETE FROM saved_jobs")
    suspend fun deleteAllSavedJobs()

    // Saved Searches
    @Query("SELECT * FROM saved_searches ORDER BY createdAtMillis DESC")
    fun observeSavedSearches(): Flow<List<SavedSearchEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSavedSearch(search: SavedSearchEntity): Long

    @Update
    suspend fun updateSavedSearch(search: SavedSearchEntity)

    @Query("DELETE FROM saved_searches WHERE id = :id")
    suspend fun deleteSavedSearch(id: Long)

    @Query("DELETE FROM saved_searches")
    suspend fun deleteAllSavedSearches()

    // Applications
    @Query("SELECT * FROM applications ORDER BY updatedAtMillis DESC")
    fun observeApplications(): Flow<List<ApplicationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertApplication(application: ApplicationEntity): Long

    @Query("DELETE FROM applications WHERE id = :id")
    suspend fun deleteApplication(id: Long)

    @Query("DELETE FROM applications")
    suspend fun deleteAllApplications()

    // Resume Documents
    @Query("SELECT * FROM resume_documents ORDER BY createdAtMillis DESC")
    fun observeResumeDocuments(): Flow<List<ResumeDocumentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertResumeDocument(doc: ResumeDocumentEntity): Long

    @Query("DELETE FROM resume_documents WHERE id = :id")
    suspend fun deleteResumeDocument(id: Long)

    @Query("DELETE FROM resume_documents")
    suspend fun deleteAllResumeDocuments()

    // Resume Versions
    @Query("SELECT * FROM resume_versions ORDER BY updatedAtMillis DESC")
    fun observeResumeVersions(): Flow<List<ResumeVersionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertResumeVersion(version: ResumeVersionEntity): Long

    @Query("DELETE FROM resume_versions WHERE id = :id")
    suspend fun deleteResumeVersion(id: Long)

    @Query("DELETE FROM resume_versions")
    suspend fun deleteAllResumeVersions()

    // Interview Sessions
    @Query("SELECT * FROM interview_sessions ORDER BY savedAtMillis DESC")
    fun observeInterviewSessions(): Flow<List<InterviewSessionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertInterviewSession(session: InterviewSessionEntity): Long

    @Query("DELETE FROM interview_sessions WHERE id = :id")
    suspend fun deleteInterviewSession(id: Long)

    @Query("DELETE FROM interview_sessions")
    suspend fun deleteAllInterviewSessions()

    // Notifications
    @Query("SELECT * FROM app_notifications ORDER BY createdAtMillis DESC")
    fun observeNotifications(): Flow<List<AppNotificationEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotification(notification: AppNotificationEntity): Long

    @Query("UPDATE app_notifications SET isRead = 1 WHERE id = :id")
    suspend fun markNotificationRead(id: Long)

    @Query("UPDATE app_notifications SET isRead = 1")
    suspend fun markAllNotificationsRead()

    @Query("DELETE FROM app_notifications")
    suspend fun deleteAllNotifications()

    // Job Feedback
    @Query("SELECT * FROM job_feedback")
    fun observeJobFeedback(): Flow<List<JobFeedbackEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertJobFeedback(feedback: JobFeedbackEntity)

    @Query("DELETE FROM job_feedback")
    suspend fun deleteAllJobFeedback()
}
