package com.example.data.ai

import com.example.BuildConfig
import com.example.model.CandidateProfile
import com.example.model.InterviewPracticeMode
import com.example.model.InterviewTurn
import com.example.model.Job
import com.example.model.JobApplicationItem
import com.example.model.ResumeLanguage
import com.example.model.ResumeSections
import com.example.model.SearchFilters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AiChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val proposedFilters: SearchFilters? = null,
    val referencedJobId: String? = null,
    val referencedJobTitle: String? = null,
    val sourceUrl: String? = null,
    val isError: Boolean = false
)

data class AiInterviewFeedback(
    val clarityNote: String,
    val specificityNote: String,
    val requirementAlignmentNote: String,
    val starTip: String
)

data class AiResumeSuggestion(
    val sectionName: String,
    val suggestedText: String,
    val rationale: String
)

data class AiReflectionAction(
    val title: String,
    val evidenceSource: String
)

data class AiReflectionResponse(
    val summary: String,
    val evidenceBreakdown: List<String>,
    val suggestedActions: List<AiReflectionAction>
)

class AiServiceException(message: String) : IllegalStateException(message)

interface AiRepository {
    val isConfigured: Boolean
    val statusNotice: String

    suspend fun answerCareerQuestion(
        question: String,
        profile: CandidateProfile,
        focusedJob: Job?,
        availableJobs: List<Job>,
        consentGranted: Boolean
    ): Result<AiChatMessage>

    suspend fun generateInterviewQuestion(
        job: Job,
        profile: CandidateProfile,
        mode: InterviewPracticeMode,
        turnIndex: Int,
        consentGranted: Boolean
    ): Result<String>

    suspend fun evaluateInterviewAnswer(
        job: Job,
        question: String,
        answer: String,
        mode: InterviewPracticeMode,
        consentGranted: Boolean
    ): Result<AiInterviewFeedback>

    suspend fun summarizeInterviewSession(
        job: Job,
        turns: List<InterviewTurn>,
        consentGranted: Boolean
    ): Result<String>

    suspend fun generateResumeSuggestions(
        sections: ResumeSections,
        targetJob: Job?,
        profile: CandidateProfile,
        language: ResumeLanguage,
        consentGranted: Boolean
    ): Result<List<AiResumeSuggestion>>

    suspend fun generatePostApplicationReflection(
        application: JobApplicationItem,
        job: Job?,
        profile: CandidateProfile,
        consentGranted: Boolean
    ): Result<AiReflectionResponse>
}

/**
 * Integracao real com Cloudflare Workers AI via endpoint server-side (BuildConfig.AI_ENDPOINT_URL).
 * Nenhuma chave privada (CLOUDFLARE_API_TOKEN) existe no cliente Android.
 * Falhas de rede, ausencia de configuracao ou erro de resposta retornam Result.failure explicito,
 * nunca respostas ficticias simulando IA real.
 */
class WorkersAiRepository(
    private val endpointBaseUrl: String = BuildConfig.AI_ENDPOINT_URL,
    private val accessTokenProvider: suspend () -> String? = { null }
) : AiRepository {

    private val cleanBaseUrl: String
        get() = endpointBaseUrl.trim().trimEnd('/')

    override val isConfigured: Boolean
        get() = cleanBaseUrl.startsWith("https://") || cleanBaseUrl.startsWith("http://")

    override val statusNotice: String
        get() = if (isConfigured) {
            "Assistente conectado ao endpoint server-side Cloudflare Workers AI. Sugestoes sao rascunhos revisaveis com fonte explicita."
        } else {
            "Endpoint server-side do Cloudflare Workers AI nao configurado (AI_ENDPOINT_URL). Configure a URL do Worker para ativar respostas generativas; nenhuma resposta ficticia sera exibida."
        }

    override suspend fun answerCareerQuestion(
        question: String,
        profile: CandidateProfile,
        focusedJob: Job?,
        availableJobs: List<Job>,
        consentGranted: Boolean
    ): Result<AiChatMessage> = postAiJson("/api/ai/chat", consentGranted) {
        put("consentGranted", consentGranted)
        put("question", question.trim().take(600))
        put("profile", minimizeProfile(profile))
        focusedJob?.let { put("focusedJob", minimizeJob(it)) }
        put("availableJobs", JSONArray().apply {
            availableJobs.take(5).forEach { put(minimizeJob(it)) }
        })
    }.mapCatching { root ->
        val answer = root.optString("answer").trim()
        if (answer.isBlank()) throw AiServiceException("Resposta vazia do servico de IA.")
        val proposedObj = root.optJSONObject("proposedFilters")
        val proposedFilters = proposedObj?.let { f ->
            SearchFilters(
                query = f.optString("query"),
                eligibleCountry = f.optString("eligibleCountry"),
                technology = f.optString("technology"),
                seniority = f.optString("seniority"),
                onlyWithSalary = f.optBoolean("onlyWithSalary", false)
            )
        }
        AiChatMessage(
            id = "ai_${System.currentTimeMillis()}",
            isUser = false,
            text = answer,
            proposedFilters = proposedFilters,
            referencedJobId = root.optString("referencedJobId").takeIf { it.isNotBlank() },
            referencedJobTitle = root.optString("referencedJobTitle").takeIf { it.isNotBlank() },
            sourceUrl = root.optString("sourceUrl").takeIf { it.isNotBlank() }
        )
    }

    override suspend fun generateInterviewQuestion(
        job: Job,
        profile: CandidateProfile,
        mode: InterviewPracticeMode,
        turnIndex: Int,
        consentGranted: Boolean
    ): Result<String> = postAiJson("/api/ai/interview/question", consentGranted) {
        put("consentGranted", consentGranted)
        put("job", minimizeJob(job))
        put("profile", minimizeProfile(profile))
        put("mode", mode.name)
        put("turnIndex", turnIndex)
    }.mapCatching { root ->
        root.optString("question").trim().ifBlank {
            throw AiServiceException("Nao foi possivel gerar a pergunta de entrevista.")
        }
    }

    override suspend fun evaluateInterviewAnswer(
        job: Job,
        question: String,
        answer: String,
        mode: InterviewPracticeMode,
        consentGranted: Boolean
    ): Result<AiInterviewFeedback> = postAiJson("/api/ai/interview/evaluate", consentGranted) {
        put("consentGranted", consentGranted)
        put("job", minimizeJob(job))
        put("question", question.take(500))
        put("answer", answer.take(2000))
        put("mode", mode.name)
    }.mapCatching { root ->
        AiInterviewFeedback(
            clarityNote = root.optString("clarityNote").ifBlank { "Nao informado" },
            specificityNote = root.optString("specificityNote").ifBlank { "Nao informado" },
            requirementAlignmentNote = root.optString("requirementAlignmentNote").ifBlank { "Nao informado" },
            starTip = root.optString("starTip").ifBlank { "Nao informado" }
        )
    }

    override suspend fun summarizeInterviewSession(
        job: Job,
        turns: List<InterviewTurn>,
        consentGranted: Boolean
    ): Result<String> = postAiJson("/api/ai/interview/summarize", consentGranted) {
        put("consentGranted", consentGranted)
        put("job", minimizeJob(job))
        put("turns", JSONArray().apply {
            turns.take(12).forEach { t ->
                put(JSONObject().apply {
                    put("question", t.question)
                    put("answer", t.answer)
                    put("skipped", t.skipped)
                })
            }
        })
    }.mapCatching { root ->
        root.optString("summary").trim().ifBlank {
            throw AiServiceException("Nao foi possivel resumir a sessao.")
        }
    }

    override suspend fun generateResumeSuggestions(
        sections: ResumeSections,
        targetJob: Job?,
        profile: CandidateProfile,
        language: ResumeLanguage,
        consentGranted: Boolean
    ): Result<List<AiResumeSuggestion>> = postAiJson("/api/ai/resume/suggest", consentGranted) {
        put("consentGranted", consentGranted)
        put("language", language.code)
        put("profile", minimizeProfile(profile))
        targetJob?.let { put("targetJob", minimizeJob(it)) }
        put("sections", JSONObject().apply {
            put("headline", sections.headline.take(200))
            put("summary", sections.summary.take(1200))
            put("experience", sections.experience.take(2500))
            put("skills", sections.skills.take(400))
            put("education", sections.education.take(400))
            put("languages", sections.languages.take(200))
        })
    }.mapCatching { root ->
        val arr = root.optJSONArray("suggestions") ?: JSONArray()
        buildList {
            for (i in 0 until minOf(arr.length(), 3)) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    AiResumeSuggestion(
                        sectionName = obj.optString("sectionName").ifBlank { "Sugestao" },
                        suggestedText = obj.optString("suggestedText"),
                        rationale = obj.optString("rationale")
                    )
                )
            }
        }.ifEmpty { throw AiServiceException("Nenhuma sugestao estruturada retornada.") }
    }

    override suspend fun generatePostApplicationReflection(
        application: JobApplicationItem,
        job: Job?,
        profile: CandidateProfile,
        consentGranted: Boolean
    ): Result<AiReflectionResponse> = postAiJson("/api/ai/reflection", consentGranted) {
        put("consentGranted", consentGranted)
        put("application", JSONObject().apply {
            put("jobTitle", application.jobTitle)
            put("company", application.company)
            put("status", application.status.labelPt)
            put("companyFeedback", application.companyFeedback.take(600))
            put("personalReflection", application.personalReflection.take(600))
        })
        job?.let { put("job", minimizeJob(it)) }
        put("profile", minimizeProfile(profile))
    }.mapCatching { root ->
        val evidence = mutableListOf<String>()
        val evArr = root.optJSONArray("evidenceBreakdown")
        if (evArr != null) {
            for (i in 0 until evArr.length()) {
                val item = evArr.optString(i).trim()
                if (item.isNotBlank()) evidence.add(item)
            }
        }
        val actions = mutableListOf<AiReflectionAction>()
        val actArr = root.optJSONArray("suggestedActions")
        if (actArr != null) {
            for (i in 0 until minOf(actArr.length(), 3)) {
                val o = actArr.optJSONObject(i) ?: continue
                val title = o.optString("title").trim()
                if (title.isNotBlank()) {
                    actions.add(
                        AiReflectionAction(
                            title = title,
                            evidenceSource = o.optString("evidenceSource").ifBlank { "Contexto informado" }
                        )
                    )
                }
            }
        }
        AiReflectionResponse(
            summary = root.optString("summary").ifBlank {
                throw AiServiceException("Resposta de reflexao invalida.")
            },
            evidenceBreakdown = evidence,
            suggestedActions = actions
        )
    }

    private suspend fun postAiJson(
        path: String,
        consentGranted: Boolean,
        buildBody: JSONObject.() -> Unit
    ): Result<JSONObject> = withContext(Dispatchers.IO) {
        if (!consentGranted) {
            return@withContext Result.failure(
                AiServiceException("Consentimento explicito obrigatorio antes de enviar dados para IA.")
            )
        }
        if (!isConfigured) {
            return@withContext Result.failure(
                AiServiceException("Endpoint do Cloudflare Workers AI nao configurado (AI_ENDPOINT_URL).")
            )
        }
        val accessToken = accessTokenProvider()?.trim().orEmpty()
        if (accessToken.isBlank()) {
            return@withContext Result.failure(
                AiServiceException("Entre na sua conta Supabase para usar o Assistente IA autenticado.")
            )
        }
        try {
            val payload = JSONObject().apply(buildBody).toString()
            val conn = (URL("$cleanBaseUrl$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
            try {
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val raw = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    val errMsg = runCatching { JSONObject(raw).optString("error") }.getOrNull()
                        ?.takeIf { it.isNotBlank() }
                        ?: "Erro HTTP $code ao consultar Cloudflare Workers AI."
                    return@withContext Result.failure(AiServiceException(errMsg))
                }
                Result.success(JSONObject(raw))
            } finally {
                conn.disconnect()
            }
        } catch (e: Exception) {
            Result.failure(
                AiServiceException(e.localizedMessage ?: "Falha de comunicacao com o endpoint de IA.")
            )
        }
    }

    private fun minimizeProfile(profile: CandidateProfile): JSONObject = JSONObject().apply {
        put("targetRole", profile.targetRole.take(120))
        put("seniority", profile.seniority.take(60))
        put("skills", JSONArray(profile.skills.take(20)))
        put("experienceSummary", profile.experienceSummary.take(1200))
        put("residenceCountry", profile.residenceCountry.take(80))
        put("eligibleCountries", JSONArray(profile.eligibleCountries.take(10)))
        put("workModes", JSONArray(profile.workModes.take(5)))
        put("languages", JSONArray(profile.languages.take(8)))
        put("timezonePreference", profile.timezonePreference.take(80))
    }

    private fun minimizeJob(job: Job): JSONObject = JSONObject().apply {
        put("id", job.id)
        put("title", job.title.take(180))
        put("company", job.company.take(120))
        put("workMode", job.workMode.take(60))
        put("contractType", job.contractType.take(60))
        put("seniority", job.seniority.take(60))
        put("eligibilityDisplay", job.eligibilityDisplay.take(180))
        put("languageRequirement", job.languageRequirement.take(120))
        put("timezoneRequirement", job.timezoneRequirement.take(120))
        put("salaryDisplay", job.salaryDisplay.take(120))
        put("skills", JSONArray(job.skills.take(12)))
        put("requirements", JSONArray(job.requirements.take(8)))
        put("descriptionSummary", job.descriptionSummary.take(1000))
        put("sourceName", job.sourceName.take(100))
        put("sourceUrl", job.sourceUrl.take(400))
        put("freshnessStatus", job.freshnessStatus.name)
    }
}
