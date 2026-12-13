package com.example.data.network

import com.example.model.JobFreshnessStatus
import java.net.URI
import java.util.concurrent.TimeUnit

enum class JobSourceKind {
    OFFICIAL_ATS,
    COMPANY_CAREERS,
    AGGREGATOR,
    DIRECTORY
}

data class FreshnessCheckInput(
    val sourceKind: JobSourceKind,
    val officialOpenConfirmed: Boolean,
    val isExplicitlyClosed: Boolean = false,
    val verifiedAtMillis: Long? = null,
    val publishedAtMillis: Long? = null,
    val applyUrl: String,
    val sourceUrl: String
)

object JobFreshnessValidator {
    val SEVEN_DAYS_MS: Long = TimeUnit.DAYS.toMillis(7)

    fun isValidHttpUrl(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank() || trimmed.any { it.isWhitespace() }) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host ?: return false
            host.contains('.') && !host.startsWith('.') && !host.endsWith('.')
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Regra obrigatoria (Secao 9 da ESPECIFICACAO_V1_CAREERHUB.md):
     * - Encerrada quando a fonte confirmar encerramento.
     * - Ativa confirmada SOMENTE quando:
     *   1) Fonte oficial/autorizada indicar candidatura aberta (officialOpenConfirmed == true
     *      e sourceKind == OFFICIAL_ATS ou COMPANY_CAREERS);
     *   2) applyUrl e sourceUrl sao URLs http/https validas;
     *   3) verifiedAtMillis esta presente e dentro dos ultimos 7 dias corridos (0..7 dias).
     * - Nunca marcar como confirmada apenas por consultar um agregador ou por data de publicacao recente.
     */
    fun evaluateFreshness(input: FreshnessCheckInput, nowMillis: Long): JobFreshnessStatus {
        if (input.isExplicitlyClosed) {
            return JobFreshnessStatus.CLOSED
        }
        if (!isValidHttpUrl(input.applyUrl) || !isValidHttpUrl(input.sourceUrl)) {
            return JobFreshnessStatus.UNCONFIRMED
        }
        val canOfficiallyConfirm = input.sourceKind == JobSourceKind.OFFICIAL_ATS ||
            input.sourceKind == JobSourceKind.COMPANY_CAREERS
        if (!canOfficiallyConfirm || !input.officialOpenConfirmed) {
            return JobFreshnessStatus.UNCONFIRMED
        }
        val verifiedAt = input.verifiedAtMillis ?: return JobFreshnessStatus.UNCONFIRMED
        val age = nowMillis - verifiedAt
        return if (age in 0..SEVEN_DAYS_MS) {
            JobFreshnessStatus.ACTIVE_CONFIRMED
        } else {
            JobFreshnessStatus.UNCONFIRMED
        }
    }
}
