package com.example.model

import kotlinx.serialization.Serializable

enum class JobFreshnessStatus(val labelPt: String) {
    ACTIVE_CONFIRMED("Ativa confirmada"),
    UNCONFIRMED("Disponibilidade nao confirmada"),
    CLOSED("Encerrada")
}

enum class EligibilityStatus(val labelPt: String) {
    CONFIRMED("Confirmado"),
    NOT_INFORMED("Nao informado"),
    POSSIBLE_MISMATCH("Possivel incompatibilidade")
}

enum class JobSortOrder(val labelPt: String) {
    RELEVANCE("Relevancia"),
    NEWEST("Mais recentes")
}

enum class JobFeedbackType {
    RELEVANT,
    NOT_INTERESTED,
    INCORRECT_DATA
}

enum class ApplicationStatus(val labelPt: String) {
    SALVA("Salva"),
    ENVIADA("Candidatura enviada"),
    EM_ANALISE("Em analise"),
    ENTREVISTA("Entrevista"),
    OFERTA("Oferta"),
    ENCERRADA("Encerrada")
}

enum class ResumeLanguage(val code: String, val labelPt: String) {
    PT_BR("pt-BR", "Portugues (Brasil)"),
    EN("en", "English")
}

enum class ResumeProcessingState(val labelPt: String) {
    WAITING_UPLOAD("Aguardando envio"),
    PROCESSING("Processando arquivo"),
    NEEDS_REVIEW("Revisao necessaria"),
    READY("Pronto"),
    INVALID_FORMAT("Formato invalido"),
    NO_EXTRACTABLE_TEXT("Texto nao extraivel"),
    RECOVERABLE_ERROR("Falha recuperavel")
}

enum class InterviewPracticeMode(val labelPt: String) {
    JOB_QUESTIONS("Perguntas praticas relacionadas a vaga"),
    STAR_STRUCTURE("Ajude-me a estruturar respostas com experiencias reais")
}

@Serializable
data class Job(
    val id: String,
    val title: String,
    val company: String,
    val companySlug: String? = null,
    val descriptionSummary: String,
    val requirements: List<String> = emptyList(),
    val workMode: String = "Remoto",
    val contractType: String = "Nao informado",
    val seniority: String = "Nao informado",
    val eligibleRegions: List<String> = emptyList(),
    val eligibilityDisplay: String = "Nao informado",
    val languageRequirement: String = "Nao informado",
    val timezoneRequirement: String = "Nao informado",
    val skills: List<String> = emptyList(),
    val salaryDisplay: String = "Nao informado",
    val salarySource: String = "Nao informado",
    val applyUrl: String,
    val sourceName: String,
    val sourceUrl: String,
    val additionalSources: List<String> = emptyList(),
    val publishedAtMillis: Long? = null,
    val verifiedAtMillis: Long? = null,
    val expiresAtMillis: Long? = null,
    val officialOpenConfirmed: Boolean = false,
    val freshnessStatus: JobFreshnessStatus = JobFreshnessStatus.UNCONFIRMED,
    val dedupKey: String = ""
)

data class JobMatchEvaluation(
    val job: Job,
    val eligibilityStatus: EligibilityStatus,
    val matchReasons: List<String>,
    val knownGaps: List<String>,
    val relevanceScore: Int
)

@Serializable
data class CompanyProfile(
    val slug: String,
    val name: String,
    val website: String = "",
    val careersUrl: String = "",
    val region: String = "",
    val regionDetails: String = "",
    val remotePolicy: String = "unknown",
    val remoteDetails: String = "",
    val companySize: String = "unknown",
    val technologies: List<String> = emptyList(),
    val techSummary: String = "",
    val description: String = "",
    val updatedAt: String = "",
    val sourceName: String = "remoteintech.company (diretorio comunitario)",
    val sourceUrl: String = ""
)

@Serializable
data class JobBoard(
    val name: String,
    val url: String,
    val description: String = "",
    val categories: List<String> = emptyList()
)

@Serializable
data class CandidateProfile(
    val id: String = "local_candidate",
    val targetRole: String = "",
    val seniority: String = "A definir",
    val skills: List<String> = emptyList(),
    val experienceSummary: String = "",
    val residenceCountry: String = "Brasil",
    val eligibleCountries: List<String> = listOf("Brasil", "LATAM", "Global"),
    val workModes: List<String> = listOf("100% Remoto"),
    val contractTypes: List<String> = emptyList(),
    val languages: List<String> = listOf("Portugues"),
    val timezonePreference: String = "America/Sao_Paulo (UTC-3)",
    val optionalSalaryRange: String = "",
    val portfolioLinks: List<String> = emptyList(),
    val onboardingCompleted: Boolean = false,
    val aiConsentGranted: Boolean = false,
    val alertsEnabled: Boolean = false,
    val alertFrequency: String = "Diario",
    val updatedAtMillis: Long = System.currentTimeMillis()
)

@Serializable
data class SearchFilters(
    val query: String = "",
    val eligibleCountry: String = "",
    val workMode: String = "",
    val contractType: String = "",
    val seniority: String = "",
    val technology: String = "",
    val language: String = "",
    val timezone: String = "",
    val onlyWithSalary: Boolean = false,
    val includeUnconfirmed: Boolean = false,
    val sortOrder: JobSortOrder = JobSortOrder.RELEVANCE
) {
    fun activeChips(): List<Pair<String, String>> {
        val list = mutableListOf<Pair<String, String>>()
        if (eligibleCountry.isNotBlank()) list.add("country" to "Pais: $eligibleCountry")
        if (workMode.isNotBlank()) list.add("workMode" to "Modalidade: $workMode")
        if (contractType.isNotBlank()) list.add("contract" to "Contrato: $contractType")
        if (seniority.isNotBlank()) list.add("seniority" to "Nivel: $seniority")
        if (technology.isNotBlank()) list.add("tech" to "Tech: $technology")
        if (language.isNotBlank()) list.add("lang" to "Idioma: $language")
        if (timezone.isNotBlank()) list.add("tz" to "Fuso: $timezone")
        if (onlyWithSalary) list.add("salary" to "Com salario informado")
        if (includeUnconfirmed) list.add("unconfirmed" to "Inclui nao confirmadas")
        return list
    }
}

data class SavedJobItem(
    val job: Job,
    val savedAtMillis: Long
)

data class SavedSearchItem(
    val id: Long = 0L,
    val name: String,
    val filters: SearchFilters,
    val alertsEnabled: Boolean,
    val frequency: String,
    val createdAtMillis: Long
)

data class JobApplicationItem(
    val id: Long = 0L,
    val jobId: String,
    val jobTitle: String,
    val company: String,
    val applyUrl: String,
    val sourceName: String,
    val status: ApplicationStatus,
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

@Serializable
data class ResumeSections(
    val fullName: String = "",
    val headline: String = "",
    val contactInfo: String = "",
    val summary: String = "",
    val experience: String = "",
    val skills: String = "",
    val education: String = "",
    val languages: String = ""
)

data class ResumeDocumentItem(
    val id: Long = 0L,
    val fileName: String,
    val format: String,
    val storagePath: String = "",
    val fileSizeBytes: Long = 0L,
    val extractedText: String,
    val processingState: ResumeProcessingState,
    val errorDetail: String = "",
    val consentGranted: Boolean = false,
    val createdAtMillis: Long
)

data class ResumeVersionItem(
    val id: Long = 0L,
    val sourceDocumentId: Long? = null,
    val title: String,
    val language: ResumeLanguage,
    val targetJobId: String? = null,
    val targetJobTitle: String? = null,
    val sections: ResumeSections,
    val lastExportFormat: String = "",
    val updatedAtMillis: Long
)

@Serializable
data class InterviewTurn(
    val question: String,
    val answer: String = "",
    val feedback: String = "",
    val skipped: Boolean = false
)

data class InterviewPracticeSessionItem(
    val id: Long = 0L,
    val jobId: String,
    val jobTitle: String,
    val company: String,
    val mode: InterviewPracticeMode,
    val turns: List<InterviewTurn>,
    val summary: String,
    val savedAtMillis: Long
)

data class AppNotificationItem(
    val id: Long = 0L,
    val type: String,
    val referenceId: String,
    val title: String,
    val subtitle: String,
    val createdAtMillis: Long,
    val isRead: Boolean = false
)

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
