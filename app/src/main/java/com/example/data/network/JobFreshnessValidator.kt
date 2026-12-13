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
    val expiresAtMillis: Long? = null,
    val applyUrl: String,
    val sourceUrl: String
)

object JobFreshnessValidator {
    val SEVEN_DAYS_MS: Long = TimeUnit.DAYS.toMillis(7)
    val CLOCK_SKEW_MS: Long = TimeUnit.HOURS.toMillis(1)

    fun isValidHttpUrl(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank() || trimmed.any { it.isWhitespace() }) return false
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase() ?: return false
            if (scheme != "http" && scheme != "https") return false
            val host = uri.host?.lowercase() ?: return false
            if (host == "localhost" || host == "127.0.0.1") return false
            host.contains('.') && !host.startsWith('.') && !host.endsWith('.')
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Regra obrigatoria (Secao 9 da ESPECIFICACAO_V1_CAREERHUB.md):
     * - Encerrada (CLOSED) quando a fonte confirmar encerramento/remocao (ex.: HTTP 404/410)
     *   OU quando expiresAtMillis estiver vencido (<= nowMillis) / invalido (< publishedAtMillis).
     * - Ativa confirmada (ACTIVE_CONFIRMED) SOMENTE quando:
     *   1) Fonte oficial/autorizada indicar candidatura aberta (officialOpenConfirmed == true
     *      e sourceKind == OFFICIAL_ATS ou COMPANY_CAREERS);
     *   2) applyUrl e sourceUrl sao URLs http/https validas;
     *   3) verifiedAtMillis esta presente, nao e futuro (> CLOCK_SKEW_MS) e esta dentro dos ultimos 7 dias;
     *   4) publishedAtMillis (se presente) nao esta no futuro (> CLOCK_SKEW_MS).
     * - Vagas de agregadores nunca se tornam ACTIVE_CONFIRMED apenas por serem recentes.
     */
    fun evaluateFreshness(input: FreshnessCheckInput, nowMillis: Long): JobFreshnessStatus {
        if (input.isExplicitlyClosed) {
            return JobFreshnessStatus.CLOSED
        }
        if (input.expiresAtMillis != null) {
            if (input.expiresAtMillis <= nowMillis) {
                return JobFreshnessStatus.CLOSED
            }
            if (input.publishedAtMillis != null && input.expiresAtMillis < input.publishedAtMillis) {
                return JobFreshnessStatus.CLOSED
            }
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
        if (verifiedAt <= 0L || verifiedAt > nowMillis + CLOCK_SKEW_MS) {
            return JobFreshnessStatus.UNCONFIRMED
        }
        if (input.publishedAtMillis != null && input.publishedAtMillis > nowMillis + CLOCK_SKEW_MS) {
            return JobFreshnessStatus.UNCONFIRMED
        }
        val age = nowMillis - verifiedAt
        return if (age <= SEVEN_DAYS_MS) {
            JobFreshnessStatus.ACTIVE_CONFIRMED
        } else {
            JobFreshnessStatus.UNCONFIRMED
        }
    }
}
