package com.example.data.repository

import com.example.data.local.AppNotificationEntity
import com.example.data.local.ApplicationEntity
import com.example.data.local.CandidateProfileEntity
import com.example.data.local.CareerHubDao
import com.example.data.local.InterviewSessionEntity
import com.example.data.local.JobFeedbackEntity
import com.example.data.local.ResumeDocumentEntity
import com.example.data.local.ResumeVersionEntity
import com.example.data.local.SavedJobEntity
import com.example.data.local.SavedSearchEntity
import com.example.data.network.AssetsCatalogRepository
import com.example.data.network.LiveJobsService
import com.example.model.AppNotificationItem
import com.example.model.ApplicationStatus
import com.example.model.CandidateProfile
import com.example.model.CompanyProfile
import com.example.model.InterviewPracticeMode
import com.example.model.InterviewPracticeSessionItem
import com.example.model.InterviewTurn
import com.example.model.Job
import com.example.model.JobApplicationItem
import com.example.model.JobBoard
import com.example.model.JobFeedbackType
import com.example.model.JobFreshnessStatus
import com.example.model.ResumeDocumentItem
import com.example.model.ResumeLanguage
import com.example.model.ResumeProcessingState
import com.example.model.ResumeSections
import com.example.model.ResumeVersionItem
import com.example.model.SavedJobItem
import com.example.model.SavedSearchItem
import com.example.model.SearchFilters
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class CareerHubRepository(
    private val dao: CareerHubDao,
    private val assetsCatalog: AssetsCatalogRepository,
    private val liveJobsService: LiveJobsService
) {
    private val json = Json { ignoreUnknownKeys = true }

    val profileFlow: Flow<CandidateProfile> = dao.observeProfile().map { entity ->
        entity?.toDomain() ?: CandidateProfile()
    }

    val savedJobsFlow: Flow<List<SavedJobItem>> = dao.observeSavedJobs().map { entities ->
        entities.mapNotNull { entity ->
            runCatching {
                SavedJobItem(
                    job = json.decodeFromString<Job>(entity.jobJson),
                    savedAtMillis = entity.savedAtMillis
                )
            }.getOrNull()
        }
    }

    val savedSearchesFlow: Flow<List<SavedSearchItem>> = dao.observeSavedSearches().map { entities ->
        entities.mapNotNull { entity ->
            runCatching {
                SavedSearchItem(
                    id = entity.id,
                    name = entity.name,
                    filters = json.decodeFromString<SearchFilters>(entity.filtersJson),
                    alertsEnabled = entity.alertsEnabled,
                    frequency = entity.frequency,
                    createdAtMillis = entity.createdAtMillis
                )
            }.getOrNull()
        }
    }

    val applicationsFlow: Flow<List<JobApplicationItem>> = dao.observeApplications().map { entities ->
        entities.map { it.toDomain() }
    }

    val resumeDocumentsFlow: Flow<List<ResumeDocumentItem>> = dao.observeResumeDocuments().map { entities ->
        entities.map {
            ResumeDocumentItem(
                id = it.id,
                fileName = it.fileName,
                format = it.format,
                extractedText = it.extractedText,
                processingState = ResumeProcessingState.entries.firstOrNull { st -> st.name == it.processingState }
                    ?: ResumeProcessingState.READY,
                errorDetail = it.errorDetail,
                createdAtMillis = it.createdAtMillis
            )
        }
    }

    val resumeVersionsFlow: Flow<List<ResumeVersionItem>> = dao.observeResumeVersions().map { entities ->
        entities.mapNotNull { entity ->
            runCatching {
                ResumeVersionItem(
                    id = entity.id,
                    sourceDocumentId = entity.sourceDocumentId,
                    title = entity.title,
                    language = ResumeLanguage.entries.firstOrNull { l -> l.code == entity.language }
                        ?: ResumeLanguage.PT_BR,
                    targetJobId = entity.targetJobId,
                    targetJobTitle = entity.targetJobTitle,
                    sections = json.decodeFromString<ResumeSections>(entity.sectionsJson),
                    lastExportFormat = entity.lastExportFormat,
                    updatedAtMillis = entity.updatedAtMillis
                )
            }.getOrNull()
        }
    }

    val interviewSessionsFlow: Flow<List<InterviewPracticeSessionItem>> = dao.observeInterviewSessions().map { entities ->
        entities.mapNotNull { entity ->
            runCatching {
                InterviewPracticeSessionItem(
                    id = entity.id,
                    jobId = entity.jobId,
                    jobTitle = entity.jobTitle,
                    company = entity.company,
                    mode = InterviewPracticeMode.entries.firstOrNull { m -> m.name == entity.mode }
                        ?: InterviewPracticeMode.JOB_QUESTIONS,
                    turns = json.decodeFromString<List<InterviewTurn>>(entity.turnsJson),
                    summary = entity.summary,
                    savedAtMillis = entity.savedAtMillis
                )
            }.getOrNull()
        }
    }

    val notificationsFlow: Flow<List<AppNotificationItem>> = dao.observeNotifications().map { entities ->
        entities.map {
            AppNotificationItem(
                id = it.id,
                type = it.type,
                referenceId = it.referenceId,
                title = it.title,
                subtitle = it.subtitle,
                createdAtMillis = it.createdAtMillis,
                isRead = it.isRead
            )
        }
    }

    val jobFeedbackFlow: Flow<Map<String, JobFeedbackType>> = dao.observeJobFeedback().map { list ->
        list.mapNotNull { entity ->
            val t = JobFeedbackType.entries.firstOrNull { it.name == entity.feedbackType } ?: return@mapNotNull null
            entity.jobId to t
        }.toMap()
    }

    suspend fun getCompanies(): List<CompanyProfile> = assetsCatalog.getCompanies()

    suspend fun getJobBoards(): List<JobBoard> = assetsCatalog.getJobBoards()

    suspend fun findCompany(slug: String?, name: String): CompanyProfile? =
        assetsCatalog.findCompanyBySlugOrName(slug, name)

    suspend fun fetchLiveJobs(): Result<List<Job>> {
        val companies = assetsCatalog.getCompanies()
        return liveJobsService.fetchLiveJobs(companies)
    }

    suspend fun saveProfile(profile: CandidateProfile) {
        dao.upsertProfile(profile.copy(updatedAtMillis = System.currentTimeMillis()).toEntity())
    }

    suspend fun toggleSavedJob(job: Job, currentlySaved: Boolean) {
        if (currentlySaved) {
            dao.deleteSavedJob(job.id)
        } else {
            dao.upsertSavedJob(
                SavedJobEntity(
                    jobId = job.id,
                    jobJson = json.encodeToString(job),
                    savedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    suspend fun saveSearch(
        name: String,
        filters: SearchFilters,
        alertsEnabled: Boolean,
        frequency: String
    ): Long {
        return dao.insertSavedSearch(
            SavedSearchEntity(
                name = name,
                filtersJson = json.encodeToString(filters),
                alertsEnabled = alertsEnabled,
                frequency = frequency
            )
        )
    }

    suspend fun updateSearchAlerts(item: SavedSearchItem, enabled: Boolean, frequency: String) {
        dao.updateSavedSearch(
            SavedSearchEntity(
                id = item.id,
                name = item.name,
                filtersJson = json.encodeToString(item.filters),
                alertsEnabled = enabled,
                frequency = frequency,
                createdAtMillis = item.createdAtMillis
            )
        )
    }

    suspend fun deleteSavedSearch(id: Long) = dao.deleteSavedSearch(id)

    suspend fun evaluateSavedSearchAlerts(
        liveJobs: List<Job>,
        savedSearches: List<SavedSearchItem>,
        profile: CandidateProfile,
        feedbackMap: Map<String, JobFeedbackType>
    ) {
        val activeJobs = liveJobs.filter { it.freshnessStatus == JobFreshnessStatus.ACTIVE_CONFIRMED }
        if (activeJobs.isEmpty()) return
        savedSearches.filter { it.alertsEnabled }.forEach { search ->
            val matches = MatchingEngine.filterAndSort(activeJobs, search.filters, profile, feedbackMap)
            if (matches.isNotEmpty()) {
                dao.insertNotification(
                    AppNotificationEntity(
                        type = "SAVED_SEARCH",
                        referenceId = search.id.toString(),
                        title = "Alerta: ${search.name}",
                        subtitle = "${matches.size} vaga(s) ativa(s) confirmada(s) nos ultimos 7 dias."
                    )
                )
            }
        }
    }

    suspend fun upsertApplication(item: JobApplicationItem): Long {
        val id = dao.upsertApplication(item.copy(updatedAtMillis = System.currentTimeMillis()).toEntity())
        if (item.status == ApplicationStatus.ENTREVISTA && item.interviewReminderEnabled && item.interviewDateTime.isNotBlank()) {
            dao.insertNotification(
                AppNotificationEntity(
                    type = "INTERVIEW_REMINDER",
                    referenceId = id.toString(),
                    title = "Lembrete de entrevista: ${item.company}",
                    subtitle = "${item.jobTitle} • ${item.interviewDateTime} (${item.interviewTimezone.ifBlank { "fuso local" }})"
                )
            )
        }
        return id
    }

    suspend fun deleteApplication(id: Long) = dao.deleteApplication(id)

    suspend fun insertResumeDocument(
        fileName: String,
        format: String,
        extractedText: String,
        state: ResumeProcessingState,
        errorDetail: String = ""
    ): Long {
        return dao.insertResumeDocument(
            ResumeDocumentEntity(
                fileName = fileName,
                format = format,
                extractedText = extractedText,
                processingState = state.name,
                errorDetail = errorDetail
            )
        )
    }

    suspend fun deleteResumeDocument(id: Long) = dao.deleteResumeDocument(id)

    suspend fun upsertResumeVersion(version: ResumeVersionItem): Long {
        return dao.upsertResumeVersion(
            ResumeVersionEntity(
                id = version.id,
                sourceDocumentId = version.sourceDocumentId,
                title = version.title,
                language = version.language.code,
                targetJobId = version.targetJobId,
                targetJobTitle = version.targetJobTitle,
                sectionsJson = json.encodeToString(version.sections),
                lastExportFormat = version.lastExportFormat,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteResumeVersion(id: Long) = dao.deleteResumeVersion(id)

    suspend fun saveInterviewSession(session: InterviewPracticeSessionItem): Long {
        return dao.insertInterviewSession(
            InterviewSessionEntity(
                jobId = session.jobId,
                jobTitle = session.jobTitle,
                company = session.company,
                mode = session.mode.name,
                turnsJson = json.encodeToString(session.turns),
                summary = session.summary,
                savedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun deleteInterviewSession(id: Long) = dao.deleteInterviewSession(id)

    suspend fun markNotificationRead(id: Long) = dao.markNotificationRead(id)

    suspend fun markAllNotificationsRead() = dao.markAllNotificationsRead()

    suspend fun submitJobFeedback(jobId: String, type: JobFeedbackType) {
        dao.upsertJobFeedback(JobFeedbackEntity(jobId = jobId, feedbackType = type.name))
    }

    suspend fun exportLocalDataSnapshot(): String {
        val profile = dao.getProfileOnce()?.toDomain() ?: CandidateProfile()
        return json.encodeToString(profile)
    }

    suspend fun deleteAllUserData() {
        dao.deleteProfile()
        dao.deleteAllSavedJobs()
        dao.deleteAllSavedSearches()
        dao.deleteAllApplications()
        dao.deleteAllResumeDocuments()
        dao.deleteAllResumeVersions()
        dao.deleteAllInterviewSessions()
        dao.deleteAllNotifications()
        dao.deleteAllJobFeedback()
    }

    private fun CandidateProfileEntity.toDomain(): CandidateProfile = CandidateProfile(
        id = id,
        targetRole = targetRole,
        seniority = seniority,
        skills = runCatching { json.decodeFromString<List<String>>(skillsJson) }.getOrDefault(emptyList()),
        experienceSummary = experienceSummary,
        residenceCountry = residenceCountry,
        eligibleCountries = runCatching { json.decodeFromString<List<String>>(eligibleCountriesJson) }.getOrDefault(emptyList()),
        workModes = runCatching { json.decodeFromString<List<String>>(workModesJson) }.getOrDefault(emptyList()),
        contractTypes = runCatching { json.decodeFromString<List<String>>(contractTypesJson) }.getOrDefault(emptyList()),
        languages = runCatching { json.decodeFromString<List<String>>(languagesJson) }.getOrDefault(emptyList()),
        timezonePreference = timezonePreference,
        optionalSalaryRange = optionalSalaryRange,
        portfolioLinks = runCatching { json.decodeFromString<List<String>>(portfolioLinksJson) }.getOrDefault(emptyList()),
        onboardingCompleted = onboardingCompleted,
        aiConsentGranted = aiConsentGranted,
        alertsEnabled = alertsEnabled,
        alertFrequency = alertFrequency,
        updatedAtMillis = updatedAtMillis
    )

    private fun CandidateProfile.toEntity(): CandidateProfileEntity = CandidateProfileEntity(
        id = id,
        targetRole = targetRole,
        seniority = seniority,
        skillsJson = json.encodeToString(skills),
        experienceSummary = experienceSummary,
        residenceCountry = residenceCountry,
        eligibleCountriesJson = json.encodeToString(eligibleCountries),
        workModesJson = json.encodeToString(workModes),
        contractTypesJson = json.encodeToString(contractTypes),
        languagesJson = json.encodeToString(languages),
        timezonePreference = timezonePreference,
        optionalSalaryRange = optionalSalaryRange,
        portfolioLinksJson = json.encodeToString(portfolioLinks),
        onboardingCompleted = onboardingCompleted,
        aiConsentGranted = aiConsentGranted,
        alertsEnabled = alertsEnabled,
        alertFrequency = alertFrequency,
        updatedAtMillis = updatedAtMillis
    )

    private fun ApplicationEntity.toDomain(): JobApplicationItem = JobApplicationItem(
        id = id,
        jobId = jobId,
        jobTitle = jobTitle,
        company = company,
        applyUrl = applyUrl,
        sourceName = sourceName,
        status = ApplicationStatus.entries.firstOrNull { it.name == status } ?: ApplicationStatus.SALVA,
        notes = notes,
        interviewDateTime = interviewDateTime,
        interviewTimezone = interviewTimezone,
        interviewLink = interviewLink,
        interviewNotes = interviewNotes,
        interviewReminderEnabled = interviewReminderEnabled,
        closedReason = closedReason,
        companyFeedback = companyFeedback,
        personalReflection = personalReflection,
        nextAction = nextAction,
        nextActionDone = nextActionDone,
        jobUnavailableNotice = jobUnavailableNotice,
        updatedAtMillis = updatedAtMillis
    )

    private fun JobApplicationItem.toEntity(): ApplicationEntity = ApplicationEntity(
        id = id,
        jobId = jobId,
        jobTitle = jobTitle,
        company = company,
        applyUrl = applyUrl,
        sourceName = sourceName,
        status = status.name,
        notes = notes,
        interviewDateTime = interviewDateTime,
        interviewTimezone = interviewTimezone,
        interviewLink = interviewLink,
        interviewNotes = interviewNotes,
        interviewReminderEnabled = interviewReminderEnabled,
        closedReason = closedReason,
        companyFeedback = companyFeedback,
        personalReflection = personalReflection,
        nextAction = nextAction,
        nextActionDone = nextActionDone,
        jobUnavailableNotice = jobUnavailableNotice,
        updatedAtMillis = updatedAtMillis
    )
}
