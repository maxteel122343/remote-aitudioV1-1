package com.example.data.network

import android.text.Html
import com.example.model.CompanyProfile
import com.example.model.Job
import com.example.model.JobFreshnessStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

class LiveJobsService {

    companion object {
        private const val REMOTIVE_URL = "https://remotive.com/api/remote-jobs?limit=60"
        private const val HIMALAYAS_URL = "https://himalayas.app/jobs/api?limit=40"
        private val SEVEN_DAYS_MS = TimeUnit.DAYS.toMillis(7)
    }

    suspend fun fetchLiveJobs(companies: List<CompanyProfile>): Result<List<Job>> = withContext(Dispatchers.IO) {
        try {
            val nowMillis = System.currentTimeMillis()
            val companyLookup = companies.associateBy { it.name.trim().lowercase() }

            val (remotiveJobs, himalayasJobs) = coroutineScope {
                val r = async { runCatching { fetchRemotive(nowMillis, companyLookup) } }
                val h = async { runCatching { fetchHimalayas(nowMillis, companyLookup) } }
                r.await() to h.await()
            }

            if (remotiveJobs.isFailure && himalayasJobs.isFailure) {
                val err = remotiveJobs.exceptionOrNull() ?: himalayasJobs.exceptionOrNull()
                return@withContext Result.failure(err ?: IllegalStateException("Falha ao consultar fontes de vagas."))
            }

            val combined = (remotiveJobs.getOrDefault(emptyList()) + himalayasJobs.getOrDefault(emptyList()))
            val deduped = deduplicateJobs(combined)
            Result.success(deduped)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun fetchUrl(urlString: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "CareerHubAndroid/1.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code ao consultar $urlString")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchRemotive(nowMillis: Long, companyLookup: Map<String, CompanyProfile>): List<Job> {
        val raw = fetchUrl(REMOTIVE_URL)
        val root = JSONObject(raw)
        val arr = root.optJSONArray("jobs") ?: return emptyList()
        val list = mutableListOf<Job>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val company = obj.optString("company_name").trim()
            val url = obj.optString("url").trim()
            if (title.isBlank() || company.isBlank() || url.isBlank()) continue

            val pubStr = obj.optString("publication_date").trim()
            val pubMillis = parseIsoDateMillis(pubStr)
            val freshness = computeFreshness(pubMillis, nowMillis, url)

            val rawLocation = obj.optString("candidate_required_location").trim()
            val eligibleList = parseEligibleRegions(rawLocation)
            val eligibilityDisplay = if (rawLocation.isBlank()) "Nao informado" else rawLocation

            val rawSalary = obj.optString("salary").trim()
            val salaryDisplay = if (rawSalary.isBlank()) "Nao informado" else rawSalary
            val salarySource = if (rawSalary.isBlank()) "Nao informado" else "Remotive (anuncio original)"

            val rawDesc = stripHtml(obj.optString("description"))
            val summary = rawDesc.take(520).let { if (rawDesc.length > 520) "$it..." else it }
            val requirements = extractRequirements(rawDesc)
            val tagsArray = obj.optJSONArray("tags")
            val skills = mutableListOf<String>()
            if (tagsArray != null) {
                for (t in 0 until minOf(tagsArray.length(), 8)) {
                    val tag = tagsArray.optString(t).trim()
                    if (tag.isNotBlank()) skills.add(tag)
                }
            }
            val jobType = mapContractType(obj.optString("job_type"))
            val seniority = inferSeniority(title)
            val companySlug = companyLookup[company.lowercase()]?.slug

            list.add(
                Job(
                    id = "remotive_${obj.optLong("id", i.toLong())}",
                    title = title,
                    company = company,
                    companySlug = companySlug,
                    descriptionSummary = summary.ifBlank { "Descricao detalhada disponivel no link oficial da vaga." },
                    requirements = requirements,
                    workMode = "100% Remoto",
                    contractType = jobType,
                    seniority = seniority,
                    eligibleRegions = eligibleList,
                    eligibilityDisplay = eligibilityDisplay,
                    languageRequirement = inferLanguage(rawDesc, rawLocation),
                    timezoneRequirement = inferTimezone(rawDesc, rawLocation),
                    skills = skills.ifEmpty { inferTechSkills("$title $rawDesc") },
                    salaryDisplay = salaryDisplay,
                    salarySource = salarySource,
                    applyUrl = url,
                    sourceName = "Remotive API",
                    sourceUrl = url,
                    publishedAtMillis = pubMillis,
                    verifiedAtMillis = nowMillis,
                    freshnessStatus = freshness,
                    dedupKey = buildDedupKey(url, company, title)
                )
            )
        }
        return list
    }

    private fun fetchHimalayas(nowMillis: Long, companyLookup: Map<String, CompanyProfile>): List<Job> {
        val raw = fetchUrl(HIMALAYAS_URL)
        val root = JSONObject(raw)
        val arr = root.optJSONArray("jobs") ?: return emptyList()
        val list = mutableListOf<Job>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val company = obj.optString("companyName").trim()
            val applyUrl = obj.optString("applicationLink").trim().ifBlank { obj.optString("guid").trim() }
            if (title.isBlank() || company.isBlank() || applyUrl.isBlank()) continue

            val pubEpochSec = obj.optLong("pubDate", 0L)
            val pubMillis = if (pubEpochSec > 0L) pubEpochSec * 1000L else null
            val freshness = computeFreshness(pubMillis, nowMillis, applyUrl)

            val locArr = obj.optJSONArray("locationRestrictions")
            val eligibleList = mutableListOf<String>()
            if (locArr != null) {
                for (l in 0 until locArr.length()) {
                    val loc = locArr.optString(l).trim()
                    if (loc.isNotBlank()) eligibleList.add(loc)
                }
            }
            val eligibilityDisplay = if (eligibleList.isEmpty()) "Nao informado" else eligibleList.joinToString(", ")

            val minSal = obj.optDouble("minSalary", Double.NaN)
            val maxSal = obj.optDouble("maxSalary", Double.NaN)
            val currency = obj.optString("currency").trim().ifBlank { "USD" }
            val salaryDisplay = when {
                !minSal.isNaN() && minSal > 0 && !maxSal.isNaN() && maxSal > 0 ->
                    "$currency ${minSal.toInt()} - ${maxSal.toInt()}"
                !minSal.isNaN() && minSal > 0 -> "$currency ${minSal.toInt()}+"
                else -> "Nao informado"
            }
            val salarySource = if (salaryDisplay == "Nao informado") "Nao informado" else "Himalayas (anuncio original)"

            val rawDesc = stripHtml(obj.optString("description").ifBlank { obj.optString("excerpt") })
            val summary = rawDesc.take(520).let { if (rawDesc.length > 520) "$it..." else it }
            val requirements = extractRequirements(rawDesc)
            val senArr = obj.optJSONArray("seniority")
            val seniority = if (senArr != null && senArr.length() > 0) {
                senArr.optString(0).trim().ifBlank { inferSeniority(title) }
            } else inferSeniority(title)

            val empType = mapContractType(obj.optString("employmentType"))
            val catArr = obj.optJSONArray("categories")
            val skills = mutableListOf<String>()
            if (catArr != null) {
                for (c in 0 until minOf(catArr.length(), 6)) {
                    val cat = catArr.optString(c).trim()
                    if (cat.isNotBlank()) skills.add(cat)
                }
            }
            val companySlug = companyLookup[company.lowercase()]?.slug
            val sourceGuid = obj.optString("guid").trim().ifBlank { applyUrl }

            list.add(
                Job(
                    id = "himalayas_${i}_${title.hashCode()}",
                    title = title,
                    company = company,
                    companySlug = companySlug,
                    descriptionSummary = summary.ifBlank { "Descricao detalhada disponivel no link oficial da vaga." },
                    requirements = requirements,
                    workMode = "100% Remoto",
                    contractType = empType,
                    seniority = seniority,
                    eligibleRegions = eligibleList,
                    eligibilityDisplay = eligibilityDisplay,
                    languageRequirement = inferLanguage(rawDesc, eligibilityDisplay),
                    timezoneRequirement = inferTimezone(rawDesc, eligibilityDisplay),
                    skills = (skills + inferTechSkills("$title $rawDesc")).distinct().take(8),
                    salaryDisplay = salaryDisplay,
                    salarySource = salarySource,
                    applyUrl = applyUrl,
                    sourceName = "Himalayas API",
                    sourceUrl = sourceGuid,
                    publishedAtMillis = pubMillis,
                    verifiedAtMillis = nowMillis,
                    freshnessStatus = freshness,
                    dedupKey = buildDedupKey(applyUrl, company, title)
                )
            )
        }
        return list
    }

    private fun computeFreshness(pubMillis: Long?, nowMillis: Long, applyUrl: String): JobFreshnessStatus {
        if (applyUrl.isBlank() || pubMillis == null) return JobFreshnessStatus.UNCONFIRMED
        val age = nowMillis - pubMillis
        return if (age in 0..SEVEN_DAYS_MS) {
            JobFreshnessStatus.ACTIVE_CONFIRMED
        } else {
            JobFreshnessStatus.UNCONFIRMED
        }
    }

    private fun deduplicateJobs(jobs: List<Job>): List<Job> {
        val byKey = linkedMapOf<String, Job>()
        for (job in jobs) {
            val key = job.dedupKey.ifBlank { "${job.company.lowercase()}|${job.title.lowercase()}" }
            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = job
            } else {
                val mergedSources = (existing.additionalSources + job.sourceName)
                    .filter { it != existing.sourceName }
                    .distinct()
                val preferred = if (existing.freshnessStatus == JobFreshnessStatus.ACTIVE_CONFIRMED) existing else job
                byKey[key] = preferred.copy(additionalSources = mergedSources)
            }
        }
        return byKey.values.toList()
    }

    private fun buildDedupKey(url: String, company: String, title: String): String {
        val cleanUrl = url.substringBefore("?").trimEnd('/').lowercase()
        val normCompany = company.lowercase().replace(Regex("[^a-z0-9]"), "")
        val normTitle = title.lowercase().replace(Regex("[^a-z0-9]"), "")
        return "$normCompany:$normTitle|${cleanUrl.hashCode()}"
    }

    private fun parseIsoDateMillis(raw: String): Long? {
        if (raw.isBlank()) return null
        return runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDate.parse(raw.take(10)).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }

    private fun stripHtml(html: String): String {
        if (html.isBlank()) return ""
        return Html.fromHtml(html, Html.FROM_HTML_MODE_COMPACT)
            .toString()
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun parseEligibleRegions(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split(",", "/", ";").map { it.trim() }.filter { it.isNotBlank() }
    }

    private fun mapContractType(raw: String): String {
        return when (raw.lowercase().trim()) {
            "full_time", "full time", "full-time" -> "Tempo integral"
            "part_time", "part time", "part-time" -> "Meio periodo"
            "contract", "contractor", "freelance" -> "Contrato / PJ"
            "internship" -> "Estagio"
            else -> if (raw.isBlank()) "Nao informado" else raw
        }
    }

    private fun inferSeniority(title: String): String {
        val t = title.lowercase()
        return when {
            "staff" in t || "principal" in t -> "Staff / Principal"
            "senior" in t || "sr." in t || "sr " in t || "sênior" in t -> "Senior"
            "lead" in t || "tech lead" in t || "manager" in t -> "Lideranca / Lead"
            "junior" in t || "jr" in t || "entry" in t -> "Junior"
            "mid" in t || "pleno" in t -> "Pleno"
            else -> "Nao informado"
        }
    }

    private fun inferLanguage(desc: String, loc: String): String {
        val text = "$desc $loc".lowercase()
        return when {
            "portuguese" in text || "português" in text -> "Portugues e Ingles"
            "spanish" in text || "latam" in text -> "Ingles / Espanhol ou Portugues"
            "fluent english" in text || "english" in text -> "Ingles"
            else -> "Nao informado"
        }
    }

    private fun inferTimezone(desc: String, loc: String): String {
        val text = "$desc $loc".lowercase()
        return when {
            "async" in text || "anywhere" in text || "worldwide" in text -> "Flexivel / Assincrono (conforme anuncio)"
            "americas" in text || "est" in text || "pst" in text || "latam" in text -> "Fusos das Americas"
            "cet" in text || "emea" in text || "europe" in text -> "Fuso Europa / EMEA"
            else -> "Nao informado"
        }
    }

    private fun inferTechSkills(text: String): List<String> {
        val lower = text.lowercase()
        val known = listOf(
            "Kotlin", "Android", "TypeScript", "JavaScript", "React", "Python", "Go",
            "Java", "Node.js", "SQL", "PostgreSQL", "AWS", "Docker", "Kubernetes",
            "Ruby", "Rust", "Flutter", "Swift", "GraphQL", "Terraform", "AI", "Product"
        )
        return known.filter { skill ->
            val key = skill.lowercase()
            Regex("\\b${Regex.escape(key)}\\b").containsMatchIn(lower)
        }.take(6)
    }

    private fun extractRequirements(desc: String): List<String> {
        if (desc.isBlank()) return emptyList()
        val sentences = desc.split(Regex("[.•\\n]"))
            .map { it.trim() }
            .filter { it.length in 24..180 }
        return sentences.take(5)
    }
}
