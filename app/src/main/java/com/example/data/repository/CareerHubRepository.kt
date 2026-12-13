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
import com.example.data.supabase.RemoteUserSnapshot
import com.example.data.supabase.SignUpResult
import com.example.data.supabase.SupabaseClient
import com.example.data.supabase.SupabaseSession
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AuthRequiredException : IllegalStateException("Faca login para salvar ou sincronizar seus dados na conta.")

class CareerHubRepository(
    private val dao: CareerHubDao,
    private val assetsCatalog: AssetsCatalogRepository,
    private val liveJobsService: LiveJobsService,
    private val supabaseClient: SupabaseClient
) {
    private val json = Json { ignoreUnknownKeys = true }

    val authSessionFlow: Flow<SupabaseSession?> = supabaseClient.sessionFlow
    val isSupabaseConfigured: Boolean get() = supabaseClient.isConfigured

    suspend fun migrateLegacySessionIfNeeded(): Result<Boolean> =
        supabaseClient.migrateLegacySessionIfNeeded()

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
                storagePath = it.storagePath,
                fileSizeBytes = it.fileSizeBytes,
                extractedText = it.extractedText,
                processingState = ResumeProcessingState.entries.firstOrNull { st -> st.name == it.processingState }
                    ?: ResumeProcessingState.READY,
                errorDetail = it.errorDetail,
                consentGranted = it.consentGranted,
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

    // Auth operations
    suspend fun signIn(email: String, password: String): Result<SupabaseSession> =
        supabaseClient.signIn(email, password)

    suspend fun signUp(email: String, password: String): Result<SignUpResult> =
        supabaseClient.signUp(email, password)

    suspend fun sendPasswordReset(email: String): Result<Unit> =
        supabaseClient.sendPasswordReset(email)

    suspend fun signOut(): Result<Unit> {
        val res = supabaseClient.signOut()
        // Never discard local data silently on logout unless user explicitly deletes it;
        // however, to protect account privacy when switching accounts, we only clear on explicit delete or keep non-PII.
        return res
    }

    suspend fun hasLocalStoredRecords(): Boolean {
        val hasProfile = dao.getProfileOnce() != null
        val hasSaved = dao.observeSavedJobs().first().isNotEmpty()
        val hasApps = dao.observeApplications().first().isNotEmpty()
        val hasSearches = dao.observeSavedSearches().first().isNotEmpty()
        val hasResumes = dao.observeResumeDocuments().first().isNotEmpty() || dao.observeResumeVersions().first().isNotEmpty()
        return hasProfile || hasSaved || hasApps || hasSearches || hasResumes
    }

    /**
     * Sincroniza da nuvem (Supabase) para o cache local Room somente quando autenticado.
     * Se houver dados locais antes da primeira sincronizacao, a UI decide explicitamente
     * entre enviar dados locais ou carregar da nuvem (nunca descarta ou sobrescreve silenciosamente).
     */
    suspend fun syncFromCloud(): Result<RemoteUserSnapshot> {
        val res = supabaseClient.fetchUserSnapshot()
        res.onSuccess { snap ->
            replaceLocalCacheWithSnapshot(snap)
        }
        return res
    }

    suspend fun pushLocalRecordsToCloudAndSync(): Result<Unit> {
        if (supabaseClient.currentSession() == null) {
            return Result.failure(AuthRequiredException())
        }
        return runCatching {
            dao.getProfileOnce()?.toDomain()?.let { supabaseClient.upsertProfile(it).getOrThrow() }
            savedJobsFlow.first().forEach { supabaseClient.upsertSavedJob(it.job).getOrThrow() }
            savedSearchesFlow.first().forEach {
                supabaseClient.insertSavedSearch(it.name, it.filters, it.alertsEnabled, it.frequency).getOrThrow()
            }
            applicationsFlow.first().forEach { supabaseClient.upsertApplication(it).getOrThrow() }
            resumeVersionsFlow.first().forEach { supabaseClient.upsertResumeVersion(it).getOrThrow() }
            interviewSessionsFlow.first().forEach { supabaseClient.insertInterviewSession(it).getOrThrow() }
            jobFeedbackFlow.first().forEach { (jobId, type) -> supabaseClient.upsertJobFeedback(jobId, type).getOrThrow() }
            val snap = supabaseClient.fetchUserSnapshot().getOrThrow()
            replaceLocalCacheWithSnapshot(snap)
        }
    }

    private suspend fun replaceLocalCacheWithSnapshot(snap: RemoteUserSnapshot) {
        clearLocalTablesOnly()
        snap.profile?.let { dao.upsertProfile(it.toEntity()) }
        snap.savedJobs.forEach {
            dao.upsertSavedJob(
                SavedJobEntity(
                    jobId = it.job.id,
                    jobJson = json.encodeToString(it.job),
                    savedAtMillis = it.savedAtMillis
                )
            )
        }
        snap.savedSearches.forEach {
            dao.insertSavedSearch(
                SavedSearchEntity(
                    id = it.id,
                    name = it.name,
                    filtersJson = json.encodeToString(it.filters),
                    alertsEnabled = it.alertsEnabled,
                    frequency = it.frequency,
                    createdAtMillis = it.createdAtMillis
                )
            )
        }
        snap.applications.forEach { dao.upsertApplication(it.toEntity()) }
        snap.resumeDocuments.forEach {
            dao.insertResumeDocument(
                ResumeDocumentEntity(
                    id = it.id,
                    fileName = it.fileName,
                    format = it.format,
                    storagePath = it.storagePath,
                    fileSizeBytes = it.fileSizeBytes,
                    extractedText = it.extractedText,
                    processingState = it.processingState.name,
                    errorDetail = it.errorDetail,
                    consentGranted = it.consentGranted,
                    createdAtMillis = it.createdAtMillis
                )
            )
        }
        snap.resumeVersions.forEach {
            dao.upsertResumeVersion(
                ResumeVersionEntity(
                    id = it.id,
                    sourceDocumentId = it.sourceDocumentId,
                    title = it.title,
                    language = it.language.code,
                    targetJobId = it.targetJobId,
                    targetJobTitle = it.targetJobTitle,
                    sectionsJson = json.encodeToString(it.sections),
                    lastExportFormat = it.lastExportFormat,
                    updatedAtMillis = it.updatedAtMillis
                )
            )
        }
        snap.interviewSessions.forEach {
            dao.insertInterviewSession(
                InterviewSessionEntity(
                    id = it.id,
                    jobId = it.jobId,
                    jobTitle = it.jobTitle,
                    company = it.company,
                    mode = it.mode.name,
                    turnsJson = json.encodeToString(it.turns),
                    summary = it.summary,
                    savedAtMillis = it.savedAtMillis
                )
            )
        }
        snap.notifications.forEach {
            dao.insertNotification(
                AppNotificationEntity(
                    id = it.id,
                    type = it.type,
                    referenceId = it.referenceId,
                    title = it.title,
                    subtitle = it.subtitle,
                    createdAtMillis = it.createdAtMillis,
                    isRead = it.isRead
                )
            )
        }
        snap.jobFeedback.forEach { (jobId, type) ->
            dao.upsertJobFeedback(JobFeedbackEntity(jobId = jobId, feedbackType = type.name))
        }
    }

    private suspend fun requireAuthenticatedSession(): SupabaseSession {
        return supabaseClient.currentSession() ?: throw AuthRequiredException()
    }

    suspend fun saveProfile(profile: CandidateProfile): Result<Unit> = runCatching {
        requireAuthenticatedSession()
        val updated = profile.copy(updatedAtMillis = System.currentTimeMillis())
        supabaseClient.upsertProfile(updated).getOrThrow()
        dao.upsertProfile(updated.toEntity())
    }

    suspend fun toggleSavedJob(job: Job, currentlySaved: Boolean): Result<Unit> = runCatching {
        requireAuthenticatedSession()
        if (currentlySaved) {
            supabaseClient.deleteSavedJob(job.id).getOrThrow()
            dao.deleteSavedJob(job.id)
        } else {
            supabaseClient.upsertSavedJob(job).getOrThrow()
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
    ): Result<Long> = runCatching {
        requireAuthenticatedSession()
        val remoteId = supabaseClient.insertSavedSearch(name, filters, alertsEnabled, frequency).getOrThrow()
        dao.insertSavedSearch(
            SavedSearchEntity(
                id = remoteId,
                name = name,
                filtersJson = json.encodeToString(filters),
                alertsEnabled = alertsEnabled,
                frequency = frequency
            )
        )
    }

    suspend fun updateSearchAlerts(item: SavedSearchItem, enabled: Boolean, frequency: String): Result<Unit> = runCatching {
        requireAuthenticatedSession()
        supabaseClient.updateSearchAlerts(item.id, enabled, frequency).getOrThrow()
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

    suspend fun deleteSavedSearch(id: Long): Result<Unit> = runCatching {
        requireAuthenticatedSession()
        supabaseClient.deleteSavedSearch(id).getOrThrow()
        dao.deleteSavedSearch(id)
    }

    suspend fun evaluateSavedSearchAlerts(
        liveJobs: List<Job>,
        savedSearches: List<SavedSearchItem>,
        profile: CandidateProfile,
        feedbackMap: Map<String, JobFeedbackType>
    ) {
        if (supabaseClient.currentSession() == null) return
        val activeJobs = liveJobs.filter { it.freshnessStatus == JobFreshnessStatus.ACTIVE_CONFIRMED }
        if (activeJobs.isEmpty()) return
        savedSearches.filter { it.alertsEnabled }.forEach { search ->
            val matches = MatchingEngine.filterAndSort(activeJobs, search.filters, profile, feedbackMap)
            if (matches.isNotEmpty()) {
                val title = "Alerta: ${search.name}"
                val subtitle = "${matches.size} vaga(s) ativa(s) confirmada(s) nos ultimos 7 dias."
                supabaseClient.insertNotification("SAVED_SEARCH", search.id.toString(), title, subtitle)
                dao.insertNotification(
                    AppNotificationEntity(
                        type = "SAVED_SEARCH",
                        referenceId = search.id.toString(),
                        title = title,
                        subtitle = subtitle
                    )
                )
            }
        }
    }

    suspend fun upsertApplication(item: JobApplicationItem): Result<Long> = runCatching {
        requireAuthenticatedSession()
        val updated = item.copy(updatedAtMillis = System.currentTimeMillis())
        val remoteId = supabaseClient.upsertApplication(updated).getOrThrow()
        val savedId = dao.upsertApplication(updated.copy(id = remoteId).toEntity())
        if (updated.status == ApplicationStatus.ENTREVISTA && updated.interviewReminderEnabled && updated.interviewDateTime.isNotBlank()) {
            val title = "Lembrete de entrevista: ${updated.company}"
            val subtitle = "${updated.jobTitle} • ${updated.interviewDateTime} (${updated.interviewTimezone.ifBlank { "fuso local" }})"
            supabaseClient.insertNotification("INTERVIEW_REMINDER", remoteId.toString(), title, subtitle)
            dao.insertNotification(
                AppNotificationEntity(
                    type = "INTERVIEW_REMINDER",
                    referenceId = remoteId.toString(),
                    title = title,
                    subtitle = subtitle
                )
            )
        }
        savedId
    }

    suspend fun deleteApplication(id: Long): Result<Unit> = runCatching {
        requireAuthenticatedSession()
        supabaseClient.deleteApplication(id).getOrThrow()
        dao.deleteApplication(id)
    }

    suspend fun uploadAndInsertResumeDocument(
        fileName: String,
        format: String,
        mimeType: String,
        fileSizeBytes: Long,
        rawBytes: ByteArray?,
        extractedText: String,
        state: ResumeProcessingState,
        errorDetail: String = "",
        consentGranted: Boolean = false
    ): Result<Long> = runCatching {
        requireAuthenticatedSession()
        var storagePath = ""
        if (rawBytes != null && mimeType.isNotBlank() && state != ResumeProcessingState.INVALID_FORMAT) {
            storagePath = supabaseClient.uploadResumeToPrivateBucket(fileName, mimeType, rawBytes).getOrThrow()
        }
        val remoteId = supabaseClient.insertResumeDocument(
            fileName = fileName,
            format = format,
            storagePath = storagePath,
            fileSizeBytes = fileSizeBytes,
            extractedText = extractedText,
            state = state,
            errorDetail = errorDetail,
            consentGranted = consentGranted
        ).getOrThrow()
        dao.insertResumeDocument(
            ResumeDocumentEntity(
                id = remoteId,
                fileName = fileName,
                format = format,
                storagePath = storagePath,
                fileSizeBytes = fileSizeBytes,
                extractedText = extractedText,
                processingState = state.name,
                errorDetail = errorDetail,
                consentGranted = consentGranted
            )
        )
    }

    suspend fun getSignedResumeUrl(storagePath: String): Result<String> =
        supabaseClient.createSignedResumeUrl(storagePath, expiresInSec = 120)

    suspend fun deleteResumeDocument(item: ResumeDocumentItem): Result<Unit> = runCatching {
        requireAuthenticatedSession()
        supabaseClient.deleteResumeDocument(item.id, item.storagePath).getOrThrow()
        dao.deleteResumeDocument(item.id)
    }

    suspend fun upsertResumeVersion(version: ResumeVersionItem): Result<Long> = runCatching {
        requireAuthenticatedSession()
        val updated = version.copy(updatedAtMillis = System.currentTimeMillis())
        val remoteId = supabaseClient.upsertResumeVersion(updated).getOrThrow()
        dao.upsertResumeVersion(
            ResumeVersionEntity(
                id = remoteId,
                sourceDocumentId = updated.sourceDocumentId,
                title = updated.title,
                language = updated.language.code,
                targetJobId = updated.targetJobId,
                targetJobTitle = updated.targetJobTitle,
                sectionsJson = json.encodeToString(updated.sections),
                lastExportFormat = updated.lastExportFormat,
                updatedAtMillis = updated.updatedAtMillis
            )
        )
    }

    suspend fun deleteResumeVersion(id: Long): Result<Unit> = runCatching {
        requireAuthenticatedSession()
        supabaseClient.deleteResumeVersion(id).getOrThrow()
        dao.deleteResumeVersion(id)
    }

    suspend fun saveInterviewSession(session: InterviewPracticeSessionItem): Result<Long> = runCatching {
        requireAuthenticatedSession()
        val remoteId = supabaseClient.insertInterviewSession(session).getOrThrow()
        dao.insertInterviewSession(
            InterviewSessionEntity(
                id = remoteId,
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

    suspend fun deleteInterviewSession(id: Long): Result<Unit> = runCatching {
        requireAuthenticatedSession()
        supabaseClient.deleteInterviewSession(id).getOrThrow()
        dao.deleteInterviewSession(id)
    }

    suspend fun markNotificationRead(id: Long) {
        if (supabaseClient.currentSession() != null) {
            supabaseClient.markNotificationRead(id)
        }
        dao.markNotificationRead(id)
    }

    suspend fun markAllNotificationsRead() {
        if (supabaseClient.currentSession() != null) {
            supabaseClient.markAllNotificationsRead()
        }
        dao.markAllNotificationsRead()
    }

    suspend fun submitJobFeedback(jobId: String, type: JobFeedbackType): Result<Unit> = runCatching {
        requireAuthenticatedSession()
        supabaseClient.upsertJobFeedback(jobId, type).getOrThrow()
        dao.upsertJobFeedback(JobFeedbackEntity(jobId = jobId, feedbackType = type.name))
    }

    suspend fun exportAccountDataJson(): Result<String> {
        return if (supabaseClient.currentSession() != null) {
            supabaseClient.exportAccountDataJson()
        } else {
            val profile = dao.getProfileOnce()?.toDomain() ?: CandidateProfile()
            Result.success(json.encodeToString(profile))
        }
    }

    suspend fun deleteAllUserData(): Result<Unit> = runCatching {
        val docs = resumeDocumentsFlow.first()
        if (supabaseClient.currentSession() != null) {
            supabaseClient.deleteAccountData(docs.map { it.storagePath }).getOrThrow()
        }
        clearLocalTablesOnly()
    }

    suspend fun clearLocalTablesOnly() {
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
