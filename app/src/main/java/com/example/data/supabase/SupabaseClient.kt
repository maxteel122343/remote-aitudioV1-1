package com.example.data.supabase

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.model.AppNotificationItem
import com.example.model.ApplicationStatus
import com.example.model.CandidateProfile
import com.example.model.InterviewPracticeMode
import com.example.model.InterviewPracticeSessionItem
import com.example.model.InterviewTurn
import com.example.model.Job
import com.example.model.JobApplicationItem
import com.example.model.JobFeedbackType
import com.example.model.ResumeDocumentItem
import com.example.model.ResumeLanguage
import com.example.model.ResumeProcessingState
import com.example.model.ResumeSections
import com.example.model.ResumeVersionItem
import com.example.model.SavedJobItem
import com.example.model.SavedSearchItem
import com.example.model.SearchFilters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

private val Context.authDataStore by preferencesDataStore(name = "careerhub_auth_prefs")

data class SupabaseSession(
    val accessToken: String,
    val refreshToken: String,
    val userId: String,
    val email: String,
    val expiresAtEpochSec: Long
)

sealed interface SignUpResult {
    data class Authenticated(val session: SupabaseSession) : SignUpResult
    data class ConfirmationRequired(val email: String) : SignUpResult
}

data class RemoteUserSnapshot(
    val profile: CandidateProfile?,
    val savedJobs: List<SavedJobItem>,
    val savedSearches: List<SavedSearchItem>,
    val applications: List<JobApplicationItem>,
    val resumeDocuments: List<ResumeDocumentItem>,
    val resumeVersions: List<ResumeVersionItem>,
    val interviewSessions: List<InterviewPracticeSessionItem>,
    val notifications: List<AppNotificationItem>,
    val jobFeedback: Map<String, JobFeedbackType>
)

/**
 * Cliente Supabase REST / Auth / Storage (apenas chave anon publica).
 * Nunca utiliza nem armazena service_role no cliente Android.
 */
class SupabaseClient(
    private val context: Context,
    private val supabaseUrl: String = BuildConfig.SUPABASE_URL,
    private val supabaseAnonKey: String = BuildConfig.SUPABASE_ANON_KEY
) {
    private val json = Json { ignoreUnknownKeys = true }

    private object Keys {
        val ACCESS_TOKEN = stringPreferencesKey("sb_access_token")
        val REFRESH_TOKEN = stringPreferencesKey("sb_refresh_token")
        val USER_ID = stringPreferencesKey("sb_user_id")
        val EMAIL = stringPreferencesKey("sb_email")
        val EXPIRES_AT = longPreferencesKey("sb_expires_at")
    }

    private val baseUrl: String get() = supabaseUrl.trim().trimEnd('/')
    private val anonKey: String get() = supabaseAnonKey.trim()

    val isConfigured: Boolean
        get() = (baseUrl.startsWith("https://") || baseUrl.startsWith("http://")) && anonKey.isNotBlank()

    val sessionFlow: Flow<SupabaseSession?> = context.authDataStore.data.map { prefs ->
        val token = prefs[Keys.ACCESS_TOKEN].orEmpty()
        val uid = prefs[Keys.USER_ID].orEmpty()
        if (token.isBlank() || uid.isBlank()) null
        else SupabaseSession(
            accessToken = token,
            refreshToken = prefs[Keys.REFRESH_TOKEN].orEmpty(),
            userId = uid,
            email = prefs[Keys.EMAIL].orEmpty(),
            expiresAtEpochSec = prefs[Keys.EXPIRES_AT] ?: 0L
        )
    }

    suspend fun currentSession(): SupabaseSession? = sessionFlow.first()

    suspend fun signIn(email: String, password: String): Result<SupabaseSession> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext Result.failure(IllegalStateException("Supabase nao configurado (SUPABASE_URL / SUPABASE_ANON_KEY)."))
        runCatching {
            val body = JSONObject().apply {
                put("email", email.trim())
                put("password", password)
            }.toString()
            val raw = httpRequest(
                method = "POST",
                url = "$baseUrl/auth/v1/token?grant_type=password",
                bodyBytes = body.toByteArray(Charsets.UTF_8),
                headers = defaultHeaders()
            )
            val session = parseAuthSession(JSONObject(raw), email.trim())
            persistSession(session)
            session
        }
    }

    suspend fun signUp(email: String, password: String): Result<SignUpResult> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext Result.failure(IllegalStateException("Supabase nao configurado (SUPABASE_URL / SUPABASE_ANON_KEY)."))
        runCatching {
            val body = JSONObject().apply {
                put("email", email.trim())
                put("password", password)
            }.toString()
            val raw = httpRequest(
                method = "POST",
                url = "$baseUrl/auth/v1/signup",
                bodyBytes = body.toByteArray(Charsets.UTF_8),
                headers = defaultHeaders()
            )
            val obj = JSONObject(raw)
            if (obj.has("access_token") && !obj.isNull("access_token")) {
                val session = parseAuthSession(obj, email.trim())
                persistSession(session)
                SignUpResult.Authenticated(session)
            } else {
                SignUpResult.ConfirmationRequired(email.trim())
            }
        }
    }

    suspend fun sendPasswordReset(email: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext Result.failure(IllegalStateException("Supabase nao configurado."))
        runCatching {
            val body = JSONObject().apply { put("email", email.trim()) }.toString()
            httpRequest(
                method = "POST",
                url = "$baseUrl/auth/v1/recover",
                bodyBytes = body.toByteArray(Charsets.UTF_8),
                headers = defaultHeaders()
            )
            Unit
        }
    }

    suspend fun signOut(): Result<Unit> = withContext(Dispatchers.IO) {
        val current = currentSession()
        if (current != null && isConfigured) {
            runCatching {
                httpRequest(
                    method = "POST",
                    url = "$baseUrl/auth/v1/logout",
                    bodyBytes = ByteArray(0),
                    headers = authHeaders(current.accessToken)
                )
            }
        }
        clearSession()
        Result.success(Unit)
    }

    private suspend fun ensureFreshSession(): Result<SupabaseSession> = withContext(Dispatchers.IO) {
        val current = currentSession()
            ?: return@withContext Result.failure(IllegalStateException("Usuario nao autenticado."))
        val nowSec = System.currentTimeMillis() / 1000L
        if (current.expiresAtEpochSec > nowSec + 45L || current.refreshToken.isBlank()) {
            return@withContext Result.success(current)
        }
        runCatching {
            val body = JSONObject().apply { put("refresh_token", current.refreshToken) }.toString()
            val raw = httpRequest(
                method = "POST",
                url = "$baseUrl/auth/v1/token?grant_type=refresh_token",
                bodyBytes = body.toByteArray(Charsets.UTF_8),
                headers = defaultHeaders()
            )
            val refreshed = parseAuthSession(JSONObject(raw), current.email)
            persistSession(refreshed)
            refreshed
        }.onFailure {
            clearSession()
        }
    }

    suspend fun fetchUserSnapshot(): Result<RemoteUserSnapshot> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val headers = authHeaders(session.accessToken)
            val profArr = JSONArray(httpRequest("GET", "$baseUrl/rest/v1/candidate_profiles?user_id=eq.${session.userId}", null, headers))
            val profile = profArr.optJSONObject(0)?.let { parseProfile(it) }

            val sjArr = JSONArray(httpRequest("GET", "$baseUrl/rest/v1/saved_jobs?user_id=eq.${session.userId}&order=saved_at.desc", null, headers))
            val savedJobs = buildList {
                for (i in 0 until sjArr.length()) {
                    val row = sjArr.optJSONObject(i) ?: continue
                    val jobObj = row.optJSONObject("job_snapshot") ?: continue
                    runCatching {
                        SavedJobItem(
                            job = json.decodeFromString<Job>(jobObj.toString()),
                            savedAtMillis = parseIsoMillis(row.optString("saved_at"))
                        )
                    }.getOrNull()?.let { add(it) }
                }
            }

            val ssArr = JSONArray(httpRequest("GET", "$baseUrl/rest/v1/saved_searches?user_id=eq.${session.userId}&order=created_at.desc", null, headers))
            val savedSearches = buildList {
                for (i in 0 until ssArr.length()) {
                    val row = ssArr.optJSONObject(i) ?: continue
                    val filtersObj = row.optJSONObject("filters") ?: JSONObject()
                    runCatching {
                        SavedSearchItem(
                            id = row.optLong("id"),
                            name = row.optString("name"),
                            filters = json.decodeFromString<SearchFilters>(filtersObj.toString()),
                            alertsEnabled = row.optBoolean("alerts_enabled", false),
                            frequency = row.optString("frequency", "Diario"),
                            createdAtMillis = parseIsoMillis(row.optString("created_at"))
                        )
                    }.getOrNull()?.let { add(it) }
                }
            }

            val appArr = JSONArray(httpRequest("GET", "$baseUrl/rest/v1/applications?user_id=eq.${session.userId}&order=updated_at.desc", null, headers))
            val applications = buildList {
                for (i in 0 until appArr.length()) {
                    val row = appArr.optJSONObject(i) ?: continue
                    add(parseApplication(row))
                }
            }

            val rdArr = JSONArray(httpRequest("GET", "$baseUrl/rest/v1/resume_documents?user_id=eq.${session.userId}&order=created_at.desc", null, headers))
            val resumeDocs = buildList {
                for (i in 0 until rdArr.length()) {
                    val row = rdArr.optJSONObject(i) ?: continue
                    add(
                        ResumeDocumentItem(
                            id = row.optLong("id"),
                            fileName = row.optString("file_name"),
                            format = row.optString("format"),
                            storagePath = row.optString("storage_path"),
                            fileSizeBytes = row.optLong("file_size_bytes"),
                            extractedText = row.optString("extracted_text"),
                            processingState = ResumeProcessingState.entries.firstOrNull {
                                it.name == row.optString("processing_state")
                            } ?: ResumeProcessingState.READY,
                            errorDetail = row.optString("error_detail"),
                            consentGranted = row.optBoolean("consent_granted", false),
                            createdAtMillis = parseIsoMillis(row.optString("created_at"))
                        )
                    )
                }
            }

            val rvArr = JSONArray(httpRequest("GET", "$baseUrl/rest/v1/resume_versions?user_id=eq.${session.userId}&order=updated_at.desc", null, headers))
            val resumeVersions = buildList {
                for (i in 0 until rvArr.length()) {
                    val row = rvArr.optJSONObject(i) ?: continue
                    val secObj = row.optJSONObject("sections") ?: JSONObject()
                    runCatching {
                        ResumeVersionItem(
                            id = row.optLong("id"),
                            sourceDocumentId = if (row.isNull("source_document_id")) null else row.optLong("source_document_id"),
                            title = row.optString("title"),
                            language = ResumeLanguage.entries.firstOrNull { it.code == row.optString("language") } ?: ResumeLanguage.PT_BR,
                            targetJobId = row.optString("target_job_id").takeIf { it.isNotBlank() && it != "null" },
                            targetJobTitle = row.optString("target_job_title").takeIf { it.isNotBlank() && it != "null" },
                            sections = json.decodeFromString<ResumeSections>(secObj.toString()),
                            lastExportFormat = row.optString("last_export_format"),
                            updatedAtMillis = parseIsoMillis(row.optString("updated_at"))
                        )
                    }.getOrNull()?.let { add(it) }
                }
            }

            val isArr = JSONArray(httpRequest("GET", "$baseUrl/rest/v1/interview_practice_sessions?user_id=eq.${session.userId}&order=saved_at.desc", null, headers))
            val sessions = buildList {
                for (i in 0 until isArr.length()) {
                    val row = isArr.optJSONObject(i) ?: continue
                    val turnsArr = row.optJSONArray("turns") ?: JSONArray()
                    runCatching {
                        InterviewPracticeSessionItem(
                            id = row.optLong("id"),
                            jobId = row.optString("job_id"),
                            jobTitle = row.optString("job_title"),
                            company = row.optString("company"),
                            mode = InterviewPracticeMode.entries.firstOrNull { it.name == row.optString("mode") }
                                ?: InterviewPracticeMode.JOB_QUESTIONS,
                            turns = json.decodeFromString<List<InterviewTurn>>(turnsArr.toString()),
                            summary = row.optString("summary"),
                            savedAtMillis = parseIsoMillis(row.optString("saved_at"))
                        )
                    }.getOrNull()?.let { add(it) }
                }
            }

            val notifArr = JSONArray(httpRequest("GET", "$baseUrl/rest/v1/notifications?user_id=eq.${session.userId}&order=created_at.desc", null, headers))
            val notifications = buildList {
                for (i in 0 until notifArr.length()) {
                    val row = notifArr.optJSONObject(i) ?: continue
                    add(
                        AppNotificationItem(
                            id = row.optLong("id"),
                            type = row.optString("type"),
                            referenceId = row.optString("reference_id"),
                            title = row.optString("title"),
                            subtitle = row.optString("subtitle"),
                            createdAtMillis = parseIsoMillis(row.optString("created_at")),
                            isRead = row.optBoolean("is_read", false)
                        )
                    )
                }
            }

            val fbArr = JSONArray(httpRequest("GET", "$baseUrl/rest/v1/job_feedback?user_id=eq.${session.userId}", null, headers))
            val feedbackMap = buildMap {
                for (i in 0 until fbArr.length()) {
                    val row = fbArr.optJSONObject(i) ?: continue
                    val type = JobFeedbackType.entries.firstOrNull { it.name == row.optString("feedback_type") } ?: continue
                    put(row.optString("job_id"), type)
                }
            }

            RemoteUserSnapshot(
                profile = profile,
                savedJobs = savedJobs,
                savedSearches = savedSearches,
                applications = applications,
                resumeDocuments = resumeDocs,
                resumeVersions = resumeVersions,
                interviewSessions = sessions,
                notifications = notifications,
                jobFeedback = feedbackMap
            )
        }
    }

    suspend fun upsertProfile(profile: CandidateProfile): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply {
                put("user_id", session.userId)
                put("target_role", profile.targetRole)
                put("seniority", profile.seniority)
                put("skills", JSONArray(profile.skills))
                put("experience_summary", profile.experienceSummary)
                put("residence_country", profile.residenceCountry)
                put("eligible_countries", JSONArray(profile.eligibleCountries))
                put("work_modes", JSONArray(profile.workModes))
                put("contract_types", JSONArray(profile.contractTypes))
                put("languages", JSONArray(profile.languages))
                put("timezone_preference", profile.timezonePreference)
                put("optional_salary_range", profile.optionalSalaryRange)
                put("portfolio_links", JSONArray(profile.portfolioLinks))
                put("onboarding_completed", profile.onboardingCompleted)
                put("ai_consent_granted", profile.aiConsentGranted)
                put("alerts_enabled", profile.alertsEnabled)
                put("alert_frequency", profile.alertFrequency)
            }
            val headers = authHeaders(session.accessToken) + ("Prefer" to "resolution=merge-duplicates")
            httpRequest("POST", "$baseUrl/rest/v1/candidate_profiles?on_conflict=user_id", payload.toString().toByteArray(), headers)
            Unit
        }
    }

    suspend fun upsertSavedJob(job: Job): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply {
                put("user_id", session.userId)
                put("job_id", job.id)
                put("job_snapshot", JSONObject(json.encodeToString(job)))
            }
            val headers = authHeaders(session.accessToken) + ("Prefer" to "resolution=merge-duplicates")
            httpRequest("POST", "$baseUrl/rest/v1/saved_jobs?on_conflict=user_id,job_id", payload.toString().toByteArray(), headers)
            Unit
        }
    }

    suspend fun deleteSavedJob(jobId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val enc = URLEncoder.encode(jobId, "UTF-8")
            httpRequest("DELETE", "$baseUrl/rest/v1/saved_jobs?user_id=eq.${session.userId}&job_id=eq.$enc", null, authHeaders(session.accessToken))
            Unit
        }
    }

    suspend fun insertSavedSearch(name: String, filters: SearchFilters, alertsEnabled: Boolean, frequency: String): Result<Long> =
        withContext(Dispatchers.IO) {
            val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
            runCatching {
                val payload = JSONObject().apply {
                    put("user_id", session.userId)
                    put("name", name)
                    put("filters", JSONObject(json.encodeToString(filters)))
                    put("alerts_enabled", alertsEnabled)
                    put("frequency", if (frequency == "Resumo semanal") "Resumo semanal" else "Diario")
                }
                val headers = authHeaders(session.accessToken) + ("Prefer" to "return=representation")
                val raw = httpRequest("POST", "$baseUrl/rest/v1/saved_searches", payload.toString().toByteArray(), headers)
                JSONArray(raw).getJSONObject(0).getLong("id")
            }
        }

    suspend fun updateSearchAlerts(id: Long, enabled: Boolean, frequency: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply {
                put("alerts_enabled", enabled)
                put("frequency", if (frequency == "Resumo semanal") "Resumo semanal" else "Diario")
            }
            httpRequest("PATCH", "$baseUrl/rest/v1/saved_searches?id=eq.$id&user_id=eq.${session.userId}", payload.toString().toByteArray(), authHeaders(session.accessToken))
            Unit
        }
    }

    suspend fun deleteSavedSearch(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            httpRequest("DELETE", "$baseUrl/rest/v1/saved_searches?id=eq.$id&user_id=eq.${session.userId}", null, authHeaders(session.accessToken))
            Unit
        }
    }

    suspend fun upsertApplication(item: JobApplicationItem): Result<Long> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply {
                put("user_id", session.userId)
                put("job_id", item.jobId)
                put("job_title", item.jobTitle)
                put("company", item.company)
                put("apply_url", item.applyUrl)
                put("source_name", item.sourceName)
                put("status", item.status.name)
                put("notes", item.notes)
                put("interview_date_time", item.interviewDateTime)
                put("interview_timezone", item.interviewTimezone)
                put("interview_link", item.interviewLink)
                put("interview_notes", item.interviewNotes)
                put("interview_reminder_enabled", item.interviewReminderEnabled)
                put("closed_reason", item.closedReason)
                put("company_feedback", item.companyFeedback)
                put("personal_reflection", item.personalReflection)
                put("next_action", item.nextAction)
                put("next_action_done", item.nextActionDone)
                put("job_unavailable_notice", item.jobUnavailableNotice)
            }
            val headers = authHeaders(session.accessToken) + ("Prefer" to "resolution=merge-duplicates,return=representation")
            val raw = httpRequest(
                "POST",
                "$baseUrl/rest/v1/applications?on_conflict=user_id,job_id",
                payload.toString().toByteArray(),
                headers
            )
            JSONArray(raw).getJSONObject(0).getLong("id")
        }
    }

    suspend fun deleteApplication(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            httpRequest("DELETE", "$baseUrl/rest/v1/applications?id=eq.$id&user_id=eq.${session.userId}", null, authHeaders(session.accessToken))
            Unit
        }
    }

    suspend fun uploadResumeToPrivateBucket(
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): Result<String> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80)
            val storagePath = "${session.userId}/${System.currentTimeMillis()}_$safeName"
            val headers = mapOf(
                "apikey" to anonKey,
                "Authorization" to "Bearer ${session.accessToken}",
                "Content-Type" to mimeType,
                "x-upsert" to "false"
            )
            httpRequest("POST", "$baseUrl/storage/v1/object/resumes/$storagePath", bytes, headers)
            storagePath
        }
    }

    suspend fun createSignedResumeUrl(storagePath: String, expiresInSec: Int = 120): Result<String> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply { put("expiresIn", expiresInSec) }.toString()
            val raw = httpRequest(
                "POST",
                "$baseUrl/storage/v1/object/sign/resumes/$storagePath",
                payload.toByteArray(),
                authHeaders(session.accessToken)
            )
            val signedPath = JSONObject(raw).getString("signedURL")
            if (signedPath.startsWith("http")) signedPath else "$baseUrl/storage/v1$signedPath"
        }
    }

    suspend fun deleteResumeObject(storagePath: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (storagePath.isBlank()) return@withContext Result.success(Unit)
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            httpRequest(
                "DELETE",
                "$baseUrl/storage/v1/object/resumes/$storagePath",
                null,
                authHeaders(session.accessToken)
            )
            Unit
        }
    }

    suspend fun insertResumeDocument(
        fileName: String,
        format: String,
        storagePath: String,
        fileSizeBytes: Long,
        extractedText: String,
        state: ResumeProcessingState,
        errorDetail: String,
        consentGranted: Boolean
    ): Result<Long> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply {
                put("user_id", session.userId)
                put("file_name", fileName)
                put("format", format)
                put("storage_path", storagePath)
                put("file_size_bytes", fileSizeBytes)
                put("extracted_text", extractedText)
                put("processing_state", state.name)
                put("error_detail", errorDetail)
                put("consent_granted", consentGranted)
            }
            val headers = authHeaders(session.accessToken) + ("Prefer" to "return=representation")
            val raw = httpRequest("POST", "$baseUrl/rest/v1/resume_documents", payload.toString().toByteArray(), headers)
            JSONArray(raw).getJSONObject(0).getLong("id")
        }
    }

    suspend fun deleteResumeDocument(id: Long, storagePath: String): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        if (storagePath.isNotBlank()) {
            deleteResumeObject(storagePath)
        }
        runCatching {
            httpRequest("DELETE", "$baseUrl/rest/v1/resume_documents?id=eq.$id&user_id=eq.${session.userId}", null, authHeaders(session.accessToken))
            Unit
        }
    }

    suspend fun upsertResumeVersion(version: ResumeVersionItem): Result<Long> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply {
                if (version.id > 0L) put("id", version.id)
                put("user_id", session.userId)
                version.sourceDocumentId?.let { put("source_document_id", it) }
                put("title", version.title)
                put("language", version.language.code)
                version.targetJobId?.let { put("target_job_id", it) }
                version.targetJobTitle?.let { put("target_job_title", it) }
                put("sections", JSONObject(json.encodeToString(version.sections)))
                put("last_export_format", version.lastExportFormat)
            }
            val headers = authHeaders(session.accessToken) + ("Prefer" to "resolution=merge-duplicates,return=representation")
            val raw = httpRequest("POST", "$baseUrl/rest/v1/resume_versions", payload.toString().toByteArray(), headers)
            JSONArray(raw).getJSONObject(0).getLong("id")
        }
    }

    suspend fun deleteResumeVersion(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            httpRequest("DELETE", "$baseUrl/rest/v1/resume_versions?id=eq.$id&user_id=eq.${session.userId}", null, authHeaders(session.accessToken))
            Unit
        }
    }

    suspend fun insertInterviewSession(item: InterviewPracticeSessionItem): Result<Long> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply {
                put("user_id", session.userId)
                put("job_id", item.jobId)
                put("job_title", item.jobTitle)
                put("company", item.company)
                put("mode", item.mode.name)
                put("turns", JSONArray(json.encodeToString(item.turns)))
                put("summary", item.summary)
            }
            val headers = authHeaders(session.accessToken) + ("Prefer" to "return=representation")
            val raw = httpRequest("POST", "$baseUrl/rest/v1/interview_practice_sessions", payload.toString().toByteArray(), headers)
            JSONArray(raw).getJSONObject(0).getLong("id")
        }
    }

    suspend fun deleteInterviewSession(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            httpRequest("DELETE", "$baseUrl/rest/v1/interview_practice_sessions?id=eq.$id&user_id=eq.${session.userId}", null, authHeaders(session.accessToken))
            Unit
        }
    }

    suspend fun insertNotification(type: String, referenceId: String, title: String, subtitle: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
            runCatching {
                val payload = JSONObject().apply {
                    put("user_id", session.userId)
                    put("type", type)
                    put("reference_id", referenceId)
                    put("title", title)
                    put("subtitle", subtitle)
                }
                httpRequest("POST", "$baseUrl/rest/v1/notifications", payload.toString().toByteArray(), authHeaders(session.accessToken))
                Unit
            }
        }

    suspend fun markNotificationRead(id: Long): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply { put("is_read", true) }
            httpRequest("PATCH", "$baseUrl/rest/v1/notifications?id=eq.$id&user_id=eq.${session.userId}", payload.toString().toByteArray(), authHeaders(session.accessToken))
            Unit
        }
    }

    suspend fun markAllNotificationsRead(): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply { put("is_read", true) }
            httpRequest("PATCH", "$baseUrl/rest/v1/notifications?user_id=eq.${session.userId}&is_read=eq.false", payload.toString().toByteArray(), authHeaders(session.accessToken))
            Unit
        }
    }

    suspend fun upsertJobFeedback(jobId: String, type: JobFeedbackType): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = JSONObject().apply {
                put("user_id", session.userId)
                put("job_id", jobId)
                put("feedback_type", type.name)
            }
            val headers = authHeaders(session.accessToken) + ("Prefer" to "resolution=merge-duplicates")
            httpRequest("POST", "$baseUrl/rest/v1/job_feedback?on_conflict=user_id,job_id", payload.toString().toByteArray(), headers)
            Unit
        }
    }

    suspend fun exportAccountDataJson(): Result<String> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            httpRequest("POST", "$baseUrl/rest/v1/rpc/export_my_careerhub_data", "{}".toByteArray(), authHeaders(session.accessToken))
        }
    }

    suspend fun deleteAccountData(storagePaths: List<String>): Result<Unit> = withContext(Dispatchers.IO) {
        val session = ensureFreshSession().getOrElse { return@withContext Result.failure(it) }
        runCatching {
            storagePaths.filter { it.isNotBlank() }.forEach { path -> deleteResumeObject(path) }
            httpRequest("POST", "$baseUrl/rest/v1/rpc/delete_my_careerhub_data", "{}".toByteArray(), authHeaders(session.accessToken))
            signOut()
            Unit
        }
    }

    private suspend fun persistSession(session: SupabaseSession) {
        context.authDataStore.edit { prefs ->
            prefs[Keys.ACCESS_TOKEN] = session.accessToken
            prefs[Keys.REFRESH_TOKEN] = session.refreshToken
            prefs[Keys.USER_ID] = session.userId
            prefs[Keys.EMAIL] = session.email
            prefs[Keys.EXPIRES_AT] = session.expiresAtEpochSec
        }
    }

    private suspend fun clearSession() {
        context.authDataStore.edit { it.clear() }
    }

    private fun parseAuthSession(obj: JSONObject, fallbackEmail: String): SupabaseSession {
        val token = obj.getString("access_token")
        val refresh = obj.optString("refresh_token")
        val userObj = obj.optJSONObject("user")
        val uid = userObj?.optString("id").orEmpty()
        val email = userObj?.optString("email").orEmpty().ifBlank { fallbackEmail }
        val expiresIn = obj.optLong("expires_in", 3600L)
        val expiresAt = obj.optLong("expires_at", (System.currentTimeMillis() / 1000L) + expiresIn)
        return SupabaseSession(token, refresh, uid, email, expiresAt)
    }

    private fun defaultHeaders(): Map<String, String> = mapOf(
        "apikey" to anonKey,
        "Content-Type" to "application/json",
        "Accept" to "application/json"
    )

    private fun authHeaders(accessToken: String): Map<String, String> = mapOf(
        "apikey" to anonKey,
        "Authorization" to "Bearer $accessToken",
        "Content-Type" to "application/json",
        "Accept" to "application/json"
    )

    private fun httpRequest(
        method: String,
        url: String,
        bodyBytes: ByteArray?,
        headers: Map<String, String>
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 20_000
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
            if (bodyBytes != null && method in listOf("POST", "PATCH", "PUT")) {
                doOutput = true
            }
        }
        try {
            if (bodyBytes != null && method in listOf("POST", "PATCH", "PUT")) {
                conn.outputStream.use { it.write(bodyBytes) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val msg = runCatching {
                    val o = JSONObject(text)
                    o.optString("msg").ifBlank { o.optString("message").ifBlank { o.optString("error_description") } }
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Erro Supabase HTTP $code"
                throw IllegalStateException(msg)
            }
            return text
        } finally {
            conn.disconnect()
        }
    }

    private fun parseProfile(obj: JSONObject): CandidateProfile = CandidateProfile(
        id = "local_candidate",
        targetRole = obj.optString("target_role"),
        seniority = obj.optString("seniority").ifBlank { "A definir" },
        skills = jsonArrayStrings(obj.optJSONArray("skills")),
        experienceSummary = obj.optString("experience_summary"),
        residenceCountry = obj.optString("residence_country").ifBlank { "Brasil" },
        eligibleCountries = jsonArrayStrings(obj.optJSONArray("eligible_countries")),
        workModes = jsonArrayStrings(obj.optJSONArray("work_modes")),
        contractTypes = jsonArrayStrings(obj.optJSONArray("contract_types")),
        languages = jsonArrayStrings(obj.optJSONArray("languages")),
        timezonePreference = obj.optString("timezone_preference"),
        optionalSalaryRange = obj.optString("optional_salary_range"),
        portfolioLinks = jsonArrayStrings(obj.optJSONArray("portfolio_links")),
        onboardingCompleted = obj.optBoolean("onboarding_completed", false),
        aiConsentGranted = obj.optBoolean("ai_consent_granted", false),
        alertsEnabled = obj.optBoolean("alerts_enabled", false),
        alertFrequency = obj.optString("alert_frequency").ifBlank { "Diario" },
        updatedAtMillis = parseIsoMillis(obj.optString("updated_at"))
    )

    private fun parseApplication(row: JSONObject): JobApplicationItem = JobApplicationItem(
        id = row.optLong("id"),
        jobId = row.optString("job_id"),
        jobTitle = row.optString("job_title"),
        company = row.optString("company"),
        applyUrl = row.optString("apply_url"),
        sourceName = row.optString("source_name"),
        status = ApplicationStatus.entries.firstOrNull { it.name == row.optString("status") } ?: ApplicationStatus.SALVA,
        notes = row.optString("notes"),
        interviewDateTime = row.optString("interview_date_time"),
        interviewTimezone = row.optString("interview_timezone"),
        interviewLink = row.optString("interview_link"),
        interviewNotes = row.optString("interview_notes"),
        interviewReminderEnabled = row.optBoolean("interview_reminder_enabled", false),
        closedReason = row.optString("closed_reason"),
        companyFeedback = row.optString("company_feedback"),
        personalReflection = row.optString("personal_reflection"),
        nextAction = row.optString("next_action"),
        nextActionDone = row.optBoolean("next_action_done", false),
        jobUnavailableNotice = row.optBoolean("job_unavailable_notice", false),
        updatedAtMillis = parseIsoMillis(row.optString("updated_at"))
    )

    private fun jsonArrayStrings(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i).trim()
                if (s.isNotBlank()) add(s)
            }
        }
    }

    private fun parseIsoMillis(raw: String): Long {
        if (raw.isBlank()) return System.currentTimeMillis()
        return runCatching { Instant.parse(raw).toEpochMilli() }.getOrElse { System.currentTimeMillis() }
    }
}
