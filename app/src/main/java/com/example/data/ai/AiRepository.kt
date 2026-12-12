package com.example.data.ai

import com.example.data.repository.MatchingEngine
import com.example.model.CandidateProfile
import com.example.model.InterviewPracticeMode
import com.example.model.InterviewTurn
import com.example.model.Job
import com.example.model.JobApplicationItem
import com.example.model.ResumeLanguage
import com.example.model.ResumeSections
import com.example.model.SearchFilters

const val AI_FIREBASE_NOTICE =
    "Recursos de IA generativa requerem o Firebase AI Logic habilitado. Exibindo resposta de exemplo estruturada com base nos seus dados locais."

data class AiChatMessage(
    val id: String,
    val isUser: Boolean,
    val text: String,
    val proposedFilters: SearchFilters? = null,
    val referencedJobId: String? = null,
    val referencedJobTitle: String? = null,
    val sourceUrl: String? = null,
    val isPlaceholderNoticeShown: Boolean = false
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

interface AiRepository {
    suspend fun proposeFiltersFromQuery(naturalQuery: String, profile: CandidateProfile): SearchFilters
    suspend fun answerCareerQuestion(
        question: String,
        profile: CandidateProfile,
        focusedJob: Job?,
        availableJobs: List<Job>
    ): AiChatMessage

    suspend fun generateInterviewQuestion(
        job: Job,
        profile: CandidateProfile,
        mode: InterviewPracticeMode,
        turnIndex: Int
    ): String

    suspend fun evaluateInterviewAnswer(
        job: Job,
        question: String,
        answer: String,
        mode: InterviewPracticeMode
    ): AiInterviewFeedback

    suspend fun summarizeInterviewSession(
        job: Job,
        turns: List<InterviewTurn>
    ): String

    suspend fun generateResumeSuggestions(
        sections: ResumeSections,
        targetJob: Job?,
        profile: CandidateProfile,
        language: ResumeLanguage
    ): List<AiResumeSuggestion>

    suspend fun generatePostApplicationReflection(
        application: JobApplicationItem,
        job: Job?,
        profile: CandidateProfile
    ): AiReflectionResponse
}

/**
 * Placeholder implementation used when Firebase setup was declined.
 * All outputs are grounded strictly in confirmed local profile/job facts and
 * clearly labeled as structured sample responses requiring Firebase AI Logic for generative AI.
 */
class PlaceholderAiRepository : AiRepository {

    override suspend fun proposeFiltersFromQuery(
        naturalQuery: String,
        profile: CandidateProfile
    ): SearchFilters {
        val lower = naturalQuery.lowercase()
        val techs = listOf("kotlin", "android", "react", "typescript", "python", "go", "java", "node", "sql", "aws", "flutter")
        val matchedTech = techs.firstOrNull { it in lower }?.replaceFirstChar { it.uppercase() } ?: ""
        val matchedCountry = when {
            "brasil" in lower || "brazil" in lower -> "Brasil"
            "latam" in lower -> "LATAM"
            "global" in lower -> "Global"
            else -> ""
        }
        val matchedSeniority = when {
            "senior" in lower || "sênior" in lower -> "Senior"
            "pleno" in lower || "mid" in lower -> "Pleno"
            "junior" in lower || "júnior" in lower -> "Junior"
            else -> ""
        }
        val cleanedQuery = naturalQuery
            .replace(Regex("\\b(vagas?|remotas?|para|com|em|no|na|quero|buscar)\\b", RegexOption.IGNORE_CASE), "")
            .trim()
            .take(40)

        return SearchFilters(
            query = if (matchedTech.isBlank()) cleanedQuery else matchedTech,
            eligibleCountry = matchedCountry.ifBlank { profile.residenceCountry },
            technology = matchedTech,
            seniority = matchedSeniority,
            onlyWithSalary = "salário" in lower || "salario" in lower
        )
    }

    override suspend fun answerCareerQuestion(
        question: String,
        profile: CandidateProfile,
        focusedJob: Job?,
        availableJobs: List<Job>
    ): AiChatMessage {
        val lower = question.lowercase()
        if (focusedJob != null && ("vaga" in lower || "requisit" in lower || "resum" in lower || "compativ" in lower || "combina" in lower)) {
            val eval = MatchingEngine.evaluateJob(focusedJob, profile)
            val text = buildString {
                appendLine("[Exemplo local — requer Firebase AI Logic para sintese generativa]")
                appendLine()
                appendLine("Resumo factual de ${focusedJob.title} (${focusedJob.company}):")
                appendLine("- Modalidade: ${focusedJob.workMode} | Contrato: ${focusedJob.contractType}")
                appendLine("- Elegibilidade: ${focusedJob.eligibilityDisplay} (${eval.eligibilityStatus.labelPt})")
                appendLine("- Salario: ${focusedJob.salaryDisplay}")
                if (eval.matchReasons.isNotEmpty()) {
                    appendLine("\nPontos em comum com seu perfil:")
                    eval.matchReasons.forEach { appendLine("• $it") }
                }
                if (eval.knownGaps.isNotEmpty()) {
                    appendLine("\nLacunas ou dados nao informados:")
                    eval.knownGaps.forEach { appendLine("• $it") }
                }
                appendLine("\nFonte: ${focusedJob.sourceName}")
            }
            return AiChatMessage(
                id = "ai_${System.currentTimeMillis()}",
                isUser = false,
                text = text.trim(),
                referencedJobId = focusedJob.id,
                referencedJobTitle = "${focusedJob.title} — ${focusedJob.company}",
                sourceUrl = focusedJob.sourceUrl,
                isPlaceholderNoticeShown = true
            )
        }

        val proposed = proposeFiltersFromQuery(question, profile)
        val matchingCount = availableJobs.count { job ->
            val q = proposed.query.lowercase()
            q.isBlank() || job.title.lowercase().contains(q) || job.skills.any { it.lowercase().contains(q) }
        }
        val text = buildString {
            appendLine("[Exemplo local — requer Firebase AI Logic para conversa generativa]")
            appendLine()
            appendLine("Filtros sugeridos a partir do seu pedido (revise antes de aplicar):")
            if (proposed.query.isNotBlank()) appendLine("• Termo: ${proposed.query}")
            if (proposed.eligibleCountry.isNotBlank()) appendLine("• Pais/Regiao: ${proposed.eligibleCountry}")
            if (proposed.technology.isNotBlank()) appendLine("• Tecnologia: ${proposed.technology}")
            if (proposed.seniority.isNotBlank()) appendLine("• Nivel: ${proposed.seniority}")
            appendLine("\nEncontramos $matchingCount vaga(s) carregadas que podem se aproximar desses criterios. Se faltar algum detalhe do seu perfil, voce pode ajustar na aba Perfil.")
        }
        return AiChatMessage(
            id = "ai_${System.currentTimeMillis()}",
            isUser = false,
            text = text.trim(),
            proposedFilters = proposed,
            isPlaceholderNoticeShown = true
        )
    }

    override suspend fun generateInterviewQuestion(
        job: Job,
        profile: CandidateProfile,
        mode: InterviewPracticeMode,
        turnIndex: Int
    ): String {
        val mainSkill = job.skills.firstOrNull() ?: profile.skills.firstOrNull() ?: "sua area principal"
        val questions = when (mode) {
            InterviewPracticeMode.JOB_QUESTIONS -> listOf(
                "Simulacao (nao garante perguntas reais da empresa): Considerando a vaga '${job.title}' na ${job.company}, qual experiencia real voce teve usando $mainSkill que melhor se conecta aos requisitos publicados?",
                "Em um ambiente '${job.workMode}', como voce organiza comunicacao assincrona, documentacao e alinhamento com o time em entregas complexas?",
                "Olhando os requisitos da vaga (${job.requirements.firstOrNull() ?: "qualidade e colaboracao tecnica"}), qual foi o maior desafio tecnico que voce resolveu recentemente e qual resultado concreto alcancou?"
            )
            InterviewPracticeMode.STAR_STRUCTURE -> listOf(
                "Vamos estruturar um exemplo real no formato STAR (Situacao, Tarefa, Acao, Resultado) para '${job.title}': descreva uma situacao em que voce precisou resolver um problema dificil usando $mainSkill.",
                "Agora descreva um momento em que voce recebeu feedback ou precisou mudar de abordagem tecnica durante um projeto. Qual foi a sua Acao e o Resultado observavel?",
                "Para encerrar a pratica STAR: conte um caso real de colaboracao remota onde sua iniciativa evitou atrasos ou melhorou a qualidade da entrega."
            )
        }
        return questions[turnIndex % questions.size]
    }

    override suspend fun evaluateInterviewAnswer(
        job: Job,
        question: String,
        answer: String,
        mode: InterviewPracticeMode
    ): AiInterviewFeedback {
        val words = answer.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        val hasMetrics = Regex("\\d+").containsMatchIn(answer)
        val mentionsJobSkills = job.skills.any { it.lowercase() in answer.lowercase() }

        val clarity = if (words.size >= 25) {
            "Boa extensao (${words.size} palavras). Verifique se a ideia central aparece logo nas primeiras duas frases."
        } else {
            "Resposta curta (${words.size} palavras). Tente detalhar contexto e papel individual para dar mais clareza."
        }

        val specificity = if (hasMetrics) {
            "Ponto positivo: voce incluiu numeros ou marcos concretos na explicacao."
        } else {
            "Sugestao: se houver um resultado real mensuravel (tempo reduzido, entregas, escala), inclua apenas fatos que voce realmente vivenciou."
        }

        val alignment = if (mentionsJobSkills || job.skills.isEmpty()) {
            "Sua resposta dialoga com as competencias da vaga ${job.title}."
        } else {
            "A vaga destaca ${job.skills.take(3).joinToString(", ")}; se voce tiver experiencia real com alguma delas, conecte explicitamente na resposta."
        }

        val starTip = if (mode == InterviewPracticeMode.STAR_STRUCTURE) {
            "Confira os 4 blocos STAR: Situacao (contexto), Tarefa (sua responsabilidade), Acao (o que voce fez) e Resultado (efeito real)."
        } else {
            "Mantenha foco nos fatos da sua experiencia; evite generalizacoes e destaque decisoes que voce tomou."
        }

        return AiInterviewFeedback(
            clarityNote = clarity,
            specificityNote = specificity,
            requirementAlignmentNote = alignment,
            starTip = starTip
        )
    }

    override suspend fun summarizeInterviewSession(
        job: Job,
        turns: List<InterviewTurn>
    ): String {
        val answered = turns.count { !it.skipped && it.answer.isNotBlank() }
        val skipped = turns.count { it.skipped }
        return buildString {
            appendLine("Resumo da simulacao para ${job.title} (${job.company}) — exemplo estruturado:")
            appendLine("• Perguntas respondidas: $answered | Puladas: $skipped")
            appendLine("• Pontos fortes: pratica ativa alinhada ao contexto da vaga sem inventar experiencias.")
            appendLine("• Itens para revisar: releia seus exemplos destacando sua acao individual e resultados reais.")
            appendLine("\nNota: esta simulacao e um apoio textual e nao preve as perguntas reais da empresa.")
        }
    }

    override suspend fun generateResumeSuggestions(
        sections: ResumeSections,
        targetJob: Job?,
        profile: CandidateProfile,
        language: ResumeLanguage
    ): List<AiResumeSuggestion> {
        val suggestions = mutableListOf<AiResumeSuggestion>()
        val targetSkills = targetJob?.skills?.take(4).orEmpty()
        val confirmedSkills = profile.skills.filter { skill ->
            targetSkills.any { it.equals(skill, ignoreCase = true) }
        }

        if (language == ResumeLanguage.EN) {
            suggestions.add(
                AiResumeSuggestion(
                    sectionName = "Resumo profissional (English draft)",
                    suggestedText = buildString {
                        append(profile.targetRole.ifBlank { sections.headline.ifBlank { "Software Professional" } })
                        append(" based in ${profile.residenceCountry.ifBlank { "Brazil" }}, focused on remote collaboration")
                        if (profile.skills.isNotEmpty()) {
                            append(" with confirmed experience in ${profile.skills.joinToString(", ")}")
                        }
                        append(".")
                    },
                    rationale = "Rascunho em ingles baseado apenas nos dados confirmados do seu perfil (revise antes de aceitar)."
                )
            )
        } else {
            suggestions.add(
                AiResumeSuggestion(
                    sectionName = "Resumo profissional (pt-BR)",
                    suggestedText = buildString {
                        append(profile.targetRole.ifBlank { sections.headline.ifBlank { "Profissional de Tecnologia" } })
                        append(" com residencia em ${profile.residenceCountry.ifBlank { "Brasil" }}, disponibilidade para atuacao remota")
                        if (profile.skills.isNotEmpty()) {
                            append(" e foco em ${profile.skills.joinToString(", ")}")
                        }
                        append(".")
                    },
                    rationale = "Usa exclusivamente informacoes confirmadas no seu perfil."
                )
            )
        }

        if (targetJob != null && confirmedSkills.isNotEmpty()) {
            suggestions.add(
                AiResumeSuggestion(
                    sectionName = "Competencias alinhadas a vaga ${targetJob.title}",
                    suggestedText = (confirmedSkills + profile.skills).distinct().joinToString(" • "),
                    rationale = "Destaca primeiro as competencias do seu perfil que tambem aparecem nos requisitos da vaga."
                )
            )
        }
        return suggestions
    }

    override suspend fun generatePostApplicationReflection(
        application: JobApplicationItem,
        job: Job?,
        profile: CandidateProfile
    ): AiReflectionResponse {
        val hasCompanyFeedback = application.companyFeedback.isNotBlank()
        val evidence = mutableListOf<String>()
        evidence.add("Candidatura: ${application.jobTitle} (${application.company}) — status ${application.status.labelPt}")
        if (job != null && job.skills.isNotEmpty()) {
            evidence.add("Requisitos da vaga: ${job.skills.joinToString(", ")}")
        } else {
            evidence.add("Requisitos da vaga: resumo limitado ao registro salvo da candidatura")
        }
        if (profile.skills.isNotEmpty()) {
            evidence.add("Perfil confirmado: ${profile.targetRole.ifBlank { "cargo nao informado" }} | ${profile.skills.joinToString(", ")}")
        }
        if (hasCompanyFeedback) {
            evidence.add("Retorno registrado por voce: \"${application.companyFeedback.take(160)}\"")
        } else {
            evidence.add("Retorno da empresa: nao registrado — o motivo do resultado e desconhecido.")
        }

        val summary = if (hasCompanyFeedback) {
            "Com base no retorno que voce registrou e nos requisitos da vaga, organizamos ate 3 acoes praticas opcionais para sua proxima etapa."
        } else {
            "Como nao houve feedback explicito da empresa, o motivo do resultado e desconhecido. Nao inferimos capacidade profissional ou causa de decisao. Voce pode escolher uma acao pratica opcional abaixo se fizer sentido para voce."
        }

        val actions = mutableListOf<AiReflectionAction>()
        actions.add(
            AiReflectionAction(
                title = "Revisar exemplos reais de projetos para ${application.jobTitle}",
                evidenceSource = "Baseado na etapa da candidatura (${application.status.labelPt}) e nas suas experiencias confirmadas"
            )
        )
        if (job != null && job.skills.isNotEmpty()) {
            actions.add(
                AiReflectionAction(
                    title = "Destacar no curriculo experiencias reais com ${job.skills.take(2).joinToString(" e ")}",
                    evidenceSource = "Baseado nos requisitos publicados em ${job.sourceName}"
                )
            )
        }
        actions.add(
            AiReflectionAction(
                title = "Revisar preferencias de elegibilidade e fuso na sua busca",
                evidenceSource = "Baseado nas preferencias confirmadas do seu perfil"
            )
        )

        return AiReflectionResponse(
            summary = summary,
            evidenceBreakdown = evidence,
            suggestedActions = actions.take(3)
        )
    }
}
