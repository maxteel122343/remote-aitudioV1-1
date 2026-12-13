package com.example.data.repository

import com.example.model.CandidateProfile
import com.example.model.EligibilityStatus
import com.example.model.Job
import com.example.model.JobFeedbackType
import com.example.model.JobFreshnessStatus
import com.example.model.JobMatchEvaluation
import com.example.model.JobSortOrder
import com.example.model.SearchFilters

object MatchingEngine {

    private val globalKeywords = listOf("worldwide", "anywhere", "global", "remote anywhere", "work from anywhere")
    private val latamKeywords = listOf("brazil", "brasil", "latam", "latin america", "south america", "americas", "america")
    private val restrictedOtherKeywords = listOf("us only", "usa only", "united states only", "uk only", "canada only", "eu only", "europe only", "emea only", "apac only", "australia only")

    fun evaluateEligibility(job: Job, profile: CandidateProfile): EligibilityStatus {
        val regions = job.eligibleRegions.map { it.lowercase() }
        val combined = (regions + job.eligibilityDisplay.lowercase()).joinToString(" ")
        if (combined.isBlank() || combined == "nao informado") {
            return EligibilityStatus.NOT_INFORMED
        }

        val residence = profile.residenceCountry.trim().lowercase()
        val allowed = profile.eligibleCountries.map { it.trim().lowercase() }

        val matchesBrazilOrLatam = (residence == "brasil" || residence == "brazil" || "brasil" in allowed || "brazil" in allowed || "latam" in allowed) &&
            latamKeywords.any { it in combined }
        val matchesGlobal = globalKeywords.any { it in combined }
        val matchesSpecificCountry = residence.isNotBlank() && residence in combined

        if (matchesBrazilOrLatam || matchesGlobal || matchesSpecificCountry) {
            return EligibilityStatus.CONFIRMED
        }

        if (restrictedOtherKeywords.any { it in combined } || regions.isNotEmpty()) {
            return EligibilityStatus.POSSIBLE_MISMATCH
        }

        return EligibilityStatus.NOT_INFORMED
    }

    fun evaluateJob(job: Job, profile: CandidateProfile): JobMatchEvaluation {
        val eligibility = evaluateEligibility(job, profile)
        val reasons = mutableListOf<String>()
        val gaps = mutableListOf<String>()
        var score = 0

        if (job.freshnessStatus == JobFreshnessStatus.ACTIVE_CONFIRMED) {
            score += 30
            reasons.add("Fonte verificada nos ultimos 7 dias")
        }

        when (eligibility) {
            EligibilityStatus.CONFIRMED -> {
                score += 25
                reasons.add("Elegibilidade compativel (${job.eligibilityDisplay})")
            }
            EligibilityStatus.NOT_INFORMED -> {
                gaps.add("Elegibilidade geografica nao informada pela fonte")
            }
            EligibilityStatus.POSSIBLE_MISMATCH -> {
                score -= 20
                gaps.add("Possivel restricao geografica: ${job.eligibilityDisplay}")
            }
        }

        val roleTokens = profile.targetRole.lowercase().split(Regex("\\s+")).filter { it.length > 2 }
        if (roleTokens.isNotEmpty()) {
            val titleLower = job.title.lowercase()
            val matchedRole = roleTokens.filter { it in titleLower }
            if (matchedRole.isNotEmpty()) {
                score += 25
                reasons.add("Titulo alinhado ao cargo (${matchedRole.joinToString(", ")})")
            } else {
                gaps.add("Titulo nao cita diretamente '${profile.targetRole}'")
            }
        }

        if (profile.skills.isNotEmpty()) {
            val jobBlob = "${job.title} ${job.descriptionSummary} ${job.skills.joinToString(" ")}".lowercase()
            val matchedSkills = profile.skills.filter { it.lowercase() in jobBlob }
            if (matchedSkills.isNotEmpty()) {
                score += minOf(matchedSkills.size * 10, 30)
                reasons.add("Tecnologias em comum: ${matchedSkills.take(3).joinToString(", ")}")
            } else {
                gaps.add("Nenhuma das tecnologias principais do perfil aparece no resumo")
            }
        }

        if (profile.seniority.isNotBlank() && profile.seniority != "A definir" && job.seniority != "Nao informado") {
            if (job.seniority.equals(profile.seniority, ignoreCase = true)) {
                score += 10
                reasons.add("Nivel compativel (${job.seniority})")
            } else {
                gaps.add("Nivel informado na vaga: ${job.seniority}")
            }
        } else if (job.seniority == "Nao informado") {
            gaps.add("Senioridade nao informada no anuncio")
        }

        if (job.salaryDisplay != "Nao informado") {
            score += 5
            reasons.add("Faixa salarial informada")
        }

        if (reasons.isEmpty()) {
            reasons.add("Vaga remota listada em ${job.sourceName}")
        }

        return JobMatchEvaluation(
            job = job,
            eligibilityStatus = eligibility,
            matchReasons = reasons,
            knownGaps = gaps,
            relevanceScore = score
        )
    }

    fun filterAndSort(
        jobs: List<Job>,
        filters: SearchFilters,
        profile: CandidateProfile,
        feedbackMap: Map<String, JobFeedbackType>
    ): List<JobMatchEvaluation> {
        val q = filters.query.trim().lowercase()
        val country = filters.eligibleCountry.trim().lowercase()
        val tech = filters.technology.trim().lowercase()
        val sen = filters.seniority.trim().lowercase()
        val contract = filters.contractType.trim().lowercase()
        val lang = filters.language.trim().lowercase()
        val tz = filters.timezone.trim().lowercase()
        val mode = filters.workMode.trim().lowercase()

        val filtered = jobs.asSequence()
            .filter { job ->
                if (job.freshnessStatus == JobFreshnessStatus.CLOSED) return@filter false
                if (!filters.includeUnconfirmed && job.freshnessStatus != JobFreshnessStatus.ACTIVE_CONFIRMED) {
                    return@filter false
                }
                if (feedbackMap[job.id] == JobFeedbackType.NOT_INTERESTED) {
                    return@filter false
                }
                if (q.isNotBlank()) {
                    val blob = "${job.title} ${job.company} ${job.skills.joinToString(" ")} ${job.descriptionSummary}".lowercase()
                    if (!blob.contains(q)) return@filter false
                }
                if (country.isNotBlank()) {
                    val eligBlob = "${job.eligibilityDisplay} ${job.eligibleRegions.joinToString(" ")}".trim().lowercase()
                    val isUnknown = eligBlob == "nao informado" || eligBlob.isBlank()
                    val matchesBrazil = (country == "brasil" || country == "brazil") &&
                        (latamKeywords.any { it in eligBlob } || globalKeywords.any { it in eligBlob })
                    val matchesExact = country in eligBlob || globalKeywords.any { it in eligBlob }
                    // Never silently discard unknown fields unless user explicitly expects strict match? Spec says:
                    // "Nunca descartar silenciosamente vagas por campos desconhecidos."
                    if (!isUnknown && !matchesBrazil && !matchesExact) return@filter false
                }
                if (tech.isNotBlank()) {
                    val techBlob = "${job.skills.joinToString(" ")} ${job.title} ${job.descriptionSummary}".lowercase()
                    if (!techBlob.contains(tech)) return@filter false
                }
                if (sen.isNotBlank() && job.seniority != "Nao informado") {
                    if (!job.seniority.lowercase().contains(sen)) return@filter false
                }
                if (contract.isNotBlank() && job.contractType != "Nao informado") {
                    if (!job.contractType.lowercase().contains(contract)) return@filter false
                }
                if (lang.isNotBlank() && job.languageRequirement != "Nao informado") {
                    if (!job.languageRequirement.lowercase().contains(lang)) return@filter false
                }
                if (tz.isNotBlank() && job.timezoneRequirement != "Nao informado") {
                    if (!job.timezoneRequirement.lowercase().contains(tz)) return@filter false
                }
                if (mode.isNotBlank()) {
                    if (!job.workMode.lowercase().contains(mode)) return@filter false
                }
                if (filters.onlyWithSalary && job.salaryDisplay == "Nao informado") {
                    return@filter false
                }
                true
            }
            .map { evaluateJob(it, profile) }
            .toList()

        return when (filters.sortOrder) {
            JobSortOrder.RELEVANCE -> filtered.sortedWith(
                compareByDescending<JobMatchEvaluation> {
                    if (feedbackMap[it.job.id] == JobFeedbackType.RELEVANT) it.relevanceScore + 15 else it.relevanceScore
                }.thenByDescending { it.job.publishedAtMillis ?: 0L }
            )
            JobSortOrder.NEWEST -> filtered.sortedByDescending { it.job.publishedAtMillis ?: 0L }
        }
    }
}
