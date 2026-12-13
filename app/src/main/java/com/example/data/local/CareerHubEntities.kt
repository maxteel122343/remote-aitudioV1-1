package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "candidate_profile")
data class CandidateProfileEntity(
    @PrimaryKey val id: String = "local_candidate",
    val targetRole: String = "",
    val seniority: String = "A definir",
    val skillsJson: String = "[]",
    val experienceSummary: String = "",
    val residenceCountry: String = "Brasil",
    val eligibleCountriesJson: String = "[\"Brasil\",\"LATAM\",\"Global\"]",
    val workModesJson: String = "[\"100% Remoto\"]",
    val contractTypesJson: String = "[]",
    val languagesJson: String = "[\"Portugues\"]",
    val timezonePreference: String = "America/Sao_Paulo (UTC-3)",
    val optionalSalaryRange: String = "",
    val portfolioLinksJson: String = "[]",
    val onboardingCompleted: Boolean = false,
    val aiConsentGranted: Boolean = false,
    val alertsEnabled: Boolean = false,
    val alertFrequency: String = "Diario",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_jobs")
data class SavedJobEntity(
    @PrimaryKey val jobId: String,
    val jobJson: String,
    val savedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "saved_searches")
data class SavedSearchEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val filtersJson: String,
    val alertsEnabled: Boolean = false,
    val frequency: String = "Diario",
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "applications")
data class ApplicationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val jobId: String,
    val jobTitle: String,
    val company: String,
    val applyUrl: String,
    val sourceName: String,
    val status: String,
    val notes: String = "",
    val interviewDateTime: String = "",
    val interviewTimezone: String = "",
    val interviewLink: String = "",
    val interviewNotes: String = "",
    val interviewReminderEnabled: Boolean = false,
    val closedReason: String = "",
    val companyFeedback: String = "",
    val personalReflection: String = "",
    val nextAction: String = "",
    val nextActionDone: Boolean = false,
    val jobUnavailableNotice: Boolean = false,
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "resume_documents")
data class ResumeDocumentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val fileName: String,
    val format: String,
    val storagePath: String = "",
    val fileSizeBytes: Long = 0L,
    val extractedText: String,
    val processingState: String,
    val errorDetail: String = "",
    val consentGranted: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "resume_versions")
data class ResumeVersionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sourceDocumentId: Long? = null,
    val title: String,
    val language: String,
    val targetJobId: String? = null,
    val targetJobTitle: String? = null,
    val sectionsJson: String,
    val lastExportFormat: String = "",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "interview_sessions")
data class InterviewSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val jobId: String,
    val jobTitle: String,
    val company: String,
    val mode: String,
    val turnsJson: String,
    val summary: String,
    val savedAtMillis: Long = System.currentTimeMillis()
)

@Entity(tableName = "app_notifications")
data class AppNotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val type: String,
    val referenceId: String,
    val title: String,
    val subtitle: String,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val isRead: Boolean = false
)

@Entity(tableName = "job_feedback")
data class JobFeedbackEntity(
    @PrimaryKey val jobId: String,
    val feedbackType: String,
    val updatedAtMillis: Long = System.currentTimeMillis()
)
