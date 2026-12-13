package com.example.data.network

import com.example.BuildConfig
import com.example.model.CompanyProfile
import com.example.model.Job
import com.example.model.JobFreshnessStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset

data class RegisteredOfficialSource(
    val id: String,
    val name: String,
    val url: String,
    val sourceType: String,
    val allowedCollectionMethod: String,
    val officialConfirmationCapable: Boolean
)

class HttpStatusException(val statusCode: Int, message: String) : IllegalStateException(message)

class LiveJobsService {

    companion object {
        private const val REMOTIVE_URL = "https://remotive.com/api/remote-jobs?limit=60"
        private const val HIMALAYAS_URL = "https://himalayas.app/jobs/api?limit=40"
        private const val GREENHOUSE_API_HOST = "boards-api.greenhouse.io"
        private const val LEVER_API_HOST = "api.lever.co"
    }

    suspend fun fetchLiveJobs(companies: List<CompanyProfile>): Result<List<Job>> = withContext(Dispatchers.IO) {
        try {
            val nowMillis = System.currentTimeMillis()
            val companyLookup = companies.associateBy { it.name.trim().lowercase() }

            val (supabaseCatalogJobs, officialAtsOutcome, remotiveJobs, himalayasJobs) = coroutineScope {
                val s = async { runCatching { fetchSupabaseCatalogJobs(nowMillis, companyLookup) } }
                val a = async { runCatching { fetchRegisteredOfficialAtsJobs(nowMillis, companyLookup) } }
                val r = async { runCatching { fetchRemotive(nowMillis, companyLookup) } }
                val h = async { runCatching { fetchHimalayas(nowMillis, companyLookup) } }
                Quadruple(s.await(), a.await(), r.await(), h.await())
            }

            val catalog = supabaseCatalogJobs.getOrDefault(emptyList())
            val (officialJobs, deactivatedSourceUrls) = officialAtsOutcome.getOrDefault(emptyList<Job>() to emptySet())

            if (
                remotiveJobs.isFailure &&
                himalayasJobs.isFailure &&
                catalog.isEmpty() &&
                officialJobs.isEmpty()
            ) {
                val err = remotiveJobs.exceptionOrNull() ?: himalayasJobs.exceptionOrNull()
                return@withContext Result.failure(err ?: IllegalStateException("Falha ao consultar fontes de vagas."))
            }

            // Se alguma fonte oficial registrada respondeu 404/410, desativa vagas associadas do catalogo
            val reconciledCatalog = catalog.map { job ->
                val matchDeactivated = deactivatedSourceUrls.any { deadUrl ->
                    job.sourceUrl.equals(deadUrl, ignoreCase = true) ||
                        job.sourceUrl.startsWith(deadUrl.substringBefore("?"), ignoreCase = true)
                }
                if (matchDeactivated) {
                    job.copy(
                        officialOpenConfirmed = false,
                        freshnessStatus = JobFreshnessStatus.CLOSED
                    )
                } else {
                    job
                }
            }

            val combined = officialJobs +
                reconciledCatalog +
                remotiveJobs.getOrDefault(emptyList()) +
                himalayasJobs.getOrDefault(emptyList())
            val deduped = deduplicateJobs(combined)
            Result.success(deduped)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    private fun fetchUrl(urlString: String, headers: Map<String, String> = emptyMap()): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "CareerHubAndroid/1.0")
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw HttpStatusException(code, "HTTP $code ao consultar fonte publica.")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun fetchRegisteredOfficialSources(): List<RegisteredOfficialSource> {
        val baseUrl = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
        val anonKey = BuildConfig.SUPABASE_ANON_KEY.trim()
        if (baseUrl.isBlank() || anonKey.isBlank()) return emptyList()

        val raw = fetchUrl(
            "$baseUrl/rest/v1/sources?select=*&source_type=in.(official_ats,company_careers)&status=eq.active&official_confirmation_capable=eq.true",
            headers = mapOf("apikey" to anonKey, "Authorization" to "Bearer $anonKey")
        )
        val arr = JSONArray(raw)
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url").trim()
                val method = obj.optString("allowed_collection_method", "api").trim().lowercase()
                if (!JobFreshnessValidator.isValidHttpUrl(url)) continue
                if (method != "api" && method != "feed") continue
                add(
                    RegisteredOfficialSource(
                        id = obj.optString("id"),
                        name = obj.optString("name").ifBlank { "ATS Oficial" },
                        url = url,
                        sourceType = obj.optString("source_type"),
                        allowedCollectionMethod = method,
                        officialConfirmationCapable = obj.optBoolean("official_confirmation_capable", false)
                    )
                )
            }
        }
    }

    private fun fetchRegisteredOfficialAtsJobs(
        nowMillis: Long,
        companyLookup: Map<String, CompanyProfile>
    ): Pair<List<Job>, Set<String>> {
        val sources = runCatching { fetchRegisteredOfficialSources() }.getOrDefault(emptyList())
        if (sources.isEmpty()) return emptyList<Job>() to emptySet()

        val collected = mutableListOf<Job>()
        val deactivatedUrls = mutableSetOf<String>()
        for (source in sources) {
            val lowerUrl = source.url.lowercase()
            val isGreenhouse = GREENHOUSE_API_HOST in lowerUrl && "/jobs" in lowerUrl
            val isLever = LEVER_API_HOST in lowerUrl && "/v0/postings/" in lowerUrl
            if (!isGreenhouse && !isLever) continue

            try {
                val raw = fetchUrl(source.url)
                if (isGreenhouse) {
                    collected += parseGreenhouseBoardJson(
                        raw = raw,
                        sourceName = source.name,
                        sourceUrl = source.url,
                        nowMillis = nowMillis,
                        companyLookup = companyLookup
                    )
                } else {
                    collected += parseLeverPostingsJson(
                        raw = raw,
                        sourceName = source.name,
                        sourceUrl = source.url,
                        nowMillis = nowMillis,
                        companyLookup = companyLookup
                    )
                }
            } catch (err: HttpStatusException) {
                if (err.statusCode == 404 || err.statusCode == 410) {
                    deactivatedUrls += source.url
                }
            } catch (_: Exception) {
                // Falha transitoria de rede nao fabrica vagas nem apaga dados validos em cache
            }
        }
        return collected to deactivatedUrls
    }

    internal fun parseGreenhouseBoardJson(
        raw: String,
        sourceName: String,
        sourceUrl: String,
        nowMillis: Long,
        companyLookup: Map<String, CompanyProfile>,
        defaultCompanyName: String = sourceName
    ): List<Job> {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("jobs") ?: return emptyList()
        val companyName = defaultCompanyName.removeSuffix("(ATS oficial)").trim().ifBlank { "Empresa (Greenhouse)" }
        val list = mutableListOf<Job>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val applyUrl = obj.optString("absolute_url").trim()
            if (title.isBlank() || !JobFreshnessValidator.isValidHttpUrl(applyUrl) || !JobFreshnessValidator.isValidHttpUrl(sourceUrl)) {
                continue
            }

            val updatedAt = parseIsoDateMillis(obj.optString("updated_at"))
                ?: parseIsoDateMillis(obj.optString("first_published"))
            val expiresAt = parseIsoDateMillis(obj.optString("expires_at"))
            val isClosed = obj.optBoolean("is_closed", false)
            val freshness = JobFreshnessValidator.evaluateFreshness(
                FreshnessCheckInput(
                    sourceKind = JobSourceKind.OFFICIAL_ATS,
                    officialOpenConfirmed = true,
                    isExplicitlyClosed = isClosed,
                    verifiedAtMillis = nowMillis,
                    publishedAtMillis = updatedAt,
                    expiresAtMillis = expiresAt,
                    applyUrl = applyUrl,
                    sourceUrl = sourceUrl
                ),
                nowMillis = nowMillis
            )

            val locName = obj.optJSONObject("location")?.optString("name")?.trim().orEmpty()
            val rawDesc = stripHtml(obj.optString("content"))
            val summary = rawDesc.take(520).let { if (rawDesc.length > 520) "$it..." else it }
            val eligibleList = parseEligibleRegions(locName)
            val companySlug = companyLookup[companyName.lowercase()]?.slug

            list.add(
                Job(
                    id = "gh_${obj.optLong("id", i.toLong())}",
                    title = title,
                    company = companyName,
                    companySlug = companySlug,
                    descriptionSummary = summary.ifBlank { "Descricao disponivel na pagina oficial da vaga." },
                    requirements = extractRequirements(rawDesc),
                    workMode = if ("remote" in locName.lowercase() || "remoto" in locName.lowercase()) "100% Remoto" else "Nao informado",
                    contractType = "Nao informado",
                    seniority = inferSeniority(title),
                    eligibleRegions = eligibleList,
                    eligibilityDisplay = locName.ifBlank { "Nao informado" },
                    languageRequirement = inferLanguage(rawDesc, locName),
                    timezoneRequirement = inferTimezone(rawDesc, locName),
                    skills = inferTechSkills("$title $rawDesc"),
                    salaryDisplay = "Nao informado",
                    salarySource = "Nao informado",
                    applyUrl = applyUrl,
                    sourceName = "$sourceName (Greenhouse ATS oficial)",
                    sourceUrl = sourceUrl,
                    publishedAtMillis = updatedAt,
                    verifiedAtMillis = nowMillis,
                    expiresAtMillis = expiresAt,
                    officialOpenConfirmed = !isClosed,
                    freshnessStatus = freshness,
                    dedupKey = buildDedupKey(applyUrl, companyName, title)
                )
            )
        }
        return list
    }

    internal fun parseLeverPostingsJson(
        raw: String,
        sourceName: String,
        sourceUrl: String,
        nowMillis: Long,
        companyLookup: Map<String, CompanyProfile>,
        defaultCompanyName: String = sourceName
    ): List<Job> {
        val arr = JSONArray(raw)
        val companyName = defaultCompanyName.removeSuffix("(ATS oficial)").trim().ifBlank { "Empresa (Lever)" }
        val list = mutableListOf<Job>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("text").trim()
            val applyUrl = obj.optString("applyUrl").trim().ifBlank { obj.optString("hostedUrl").trim() }
            val officialPostingUrl = obj.optString("hostedUrl").trim().ifBlank { sourceUrl }
            if (title.isBlank() || !JobFreshnessValidator.isValidHttpUrl(applyUrl) || !JobFreshnessValidator.isValidHttpUrl(officialPostingUrl)) {
                continue
            }

            val createdAt = obj.optLong("createdAt", 0L).takeIf { it > 0L }
            val expiresAt = obj.optLong("expiresAt", 0L).takeIf { it > 0L }
                ?: parseIsoDateMillis(obj.optString("expires_at"))
            val stateStr = obj.optString("state").trim().lowercase()
            val isClosed = stateStr == "closed" || stateStr == "archived"

            val freshness = JobFreshnessValidator.evaluateFreshness(
                FreshnessCheckInput(
                    sourceKind = JobSourceKind.OFFICIAL_ATS,
                    officialOpenConfirmed = !isClosed,
                    isExplicitlyClosed = isClosed,
                    verifiedAtMillis = nowMillis,
                    publishedAtMillis = createdAt,
                    expiresAtMillis = expiresAt,
                    applyUrl = applyUrl,
                    sourceUrl = officialPostingUrl
                ),
                nowMillis = nowMillis
            )

            val categories = obj.optJSONObject("categories")
            val locName = categories?.optString("location")?.trim().orEmpty()
            val commitment = categories?.optString("commitment")?.trim().orEmpty()
            val workplaceType = obj.optString("workplaceType").trim().lowercase()
            val rawDesc = obj.optString("descriptionPlain").trim().ifBlank { stripHtml(obj.optString("description")) }
            val summary = rawDesc.take(520).let { if (rawDesc.length > 520) "$it..." else it }
            val companySlug = companyLookup[companyName.lowercase()]?.slug

            list.add(
                Job(
                    id = "lever_${obj.optString("id").ifBlank { i.toString() }}",
                    title = title,
                    company = companyName,
                    companySlug = companySlug,
                    descriptionSummary = summary.ifBlank { "Descricao disponivel na pagina oficial da vaga." },
                    requirements = extractRequirements(rawDesc),
                    workMode = when {
                        workplaceType == "remote" || "remote" in locName.lowercase() -> "100% Remoto"
                        workplaceType == "hybrid" -> "Hibrido"
                        else -> "Nao informado"
                    },
                    contractType = mapContractType(commitment),
                    seniority = inferSeniority(title),
                    eligibleRegions = parseEligibleRegions(locName),
                    eligibilityDisplay = locName.ifBlank { "Nao informado" },
                    languageRequirement = inferLanguage(rawDesc, locName),
                    timezoneRequirement = inferTimezone(rawDesc, locName),
                    skills = inferTechSkills("$title $rawDesc"),
                    salaryDisplay = "Nao informado",
                    salarySource = "Nao informado",
                    applyUrl = applyUrl,
                    sourceName = "$sourceName (Lever ATS oficial)",
                    sourceUrl = officialPostingUrl,
                    publishedAtMillis = createdAt,
                    verifiedAtMillis = nowMillis,
                    expiresAtMillis = expiresAt,
                    officialOpenConfirmed = !isClosed,
                    freshnessStatus = freshness,
                    dedupKey = buildDedupKey(applyUrl, companyName, title)
                )
            )
        }
        return list
    }

    internal fun parseSupabaseCatalogJson(
        raw: String,
        nowMillis: Long,
        companyLookup: Map<String, CompanyProfile>
    ): List<Job> {
        val arr = JSONArray(raw)
        val list = mutableListOf<Job>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val applyUrl = obj.optString("apply_url").trim()
            val sourceUrl = obj.optString("source_url").trim()
            val verifiedAt = parseIsoDateMillis(obj.optString("verified_at"))
            val publishedAt = parseIsoDateMillis(obj.optString("published_at"))
            val expiresAt = parseIsoDateMillis(obj.optString("expires_at"))
            val officialConfirmed = obj.optBoolean("official_open_confirmed", false)
            val explicitlyClosed = obj.optBoolean("is_explicitly_closed", false)
            val sourceKind = if (officialConfirmed) JobSourceKind.OFFICIAL_ATS else JobSourceKind.AGGREGATOR

            val freshness = JobFreshnessValidator.evaluateFreshness(
                FreshnessCheckInput(
                    sourceKind = sourceKind,
                    officialOpenConfirmed = officialConfirmed,
                    isExplicitlyClosed = explicitlyClosed,
                    verifiedAtMillis = verifiedAt,
                    publishedAtMillis = publishedAt,
                    expiresAtMillis = expiresAt,
                    applyUrl = applyUrl,
                    sourceUrl = sourceUrl
                ),
                nowMillis = nowMillis
            )

            val company = obj.optString("company").trim()
            val title = obj.optString("title").trim()
            if (title.isBlank() || company.isBlank()) continue

            list.add(
                Job(
                    id = obj.optString("id"),
                    title = title,
                    company = company,
                    companySlug = obj.optString("company_slug").takeIf { it.isNotBlank() }
                        ?: companyLookup[company.lowercase()]?.slug,
                    descriptionSummary = obj.optString("description_summary").ifBlank { "Nao informado" },
                    requirements = jsonArrayToList(obj.optJSONArray("requirements")),
                    workMode = obj.optString("work_mode").ifBlank { "100% Remoto" },
                    contractType = obj.optString("contract_type").ifBlank { "Nao informado" },
                    seniority = obj.optString("seniority").ifBlank { "Nao informado" },
                    eligibleRegions = jsonArrayToList(obj.optJSONArray("eligible_regions")),
                    eligibilityDisplay = obj.optString("eligibility_display").ifBlank { "Nao informado" },
                    languageRequirement = obj.optString("language_requirement").ifBlank { "Nao informado" },
                    timezoneRequirement = obj.optString("timezone_requirement").ifBlank { "Nao informado" },
                    skills = jsonArrayToList(obj.optJSONArray("skills")),
                    salaryDisplay = obj.optString("salary_display").ifBlank { "Nao informado" },
                    salarySource = obj.optString("salary_source").ifBlank { "Nao informado" },
                    applyUrl = applyUrl,
                    sourceName = obj.optString("source_name").ifBlank { "Catalogo oficial" },
                    sourceUrl = sourceUrl,
                    additionalSources = jsonArrayToList(obj.optJSONArray("additional_sources")),
                    publishedAtMillis = publishedAt,
                    verifiedAtMillis = verifiedAt,
                    expiresAtMillis = expiresAt,
                    officialOpenConfirmed = officialConfirmed,
                    freshnessStatus = freshness,
                    dedupKey = obj.optString("dedup_key").ifBlank { buildDedupKey(applyUrl, company, title) }
                )
            )
        }
        return list
    }

    private fun fetchSupabaseCatalogJobs(nowMillis: Long, companyLookup: Map<String, CompanyProfile>): List<Job> {
        val baseUrl = BuildConfig.SUPABASE_URL.trim().trimEnd('/')
        val anonKey = BuildConfig.SUPABASE_ANON_KEY.trim()
        if (baseUrl.isBlank() || anonKey.isBlank()) return emptyList()

        val raw = fetchUrl(
            "$baseUrl/rest/v1/jobs?select=*&order=verified_at.desc.nullslast&limit=100",
            headers = mapOf("apikey" to anonKey, "Authorization" to "Bearer $anonKey")
        )
        return parseSupabaseCatalogJson(raw, nowMillis, companyLookup)
    }

    internal fun parseRemotiveJson(raw: String, nowMillis: Long, companyLookup: Map<String, CompanyProfile>): List<Job> {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("jobs") ?: return emptyList()
        val list = mutableListOf<Job>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val company = obj.optString("company_name").trim()
            val url = obj.optString("url").trim()
            if (title.isBlank() || company.isBlank() || !JobFreshnessValidator.isValidHttpUrl(url)) continue

            val pubStr = obj.optString("publication_date").trim()
            val pubMillis = parseIsoDateMillis(pubStr)
            // Remotive is an aggregator: it does NOT provide an official employer ATS open-application confirmation
            // nor a verified_at timestamp from the official ATS. Never set verifiedAtMillis = nowMillis here.
            val verifiedAtMillis: Long? = null
            val freshness = JobFreshnessValidator.evaluateFreshness(
                FreshnessCheckInput(
                    sourceKind = JobSourceKind.AGGREGATOR,
                    officialOpenConfirmed = false,
                    isExplicitlyClosed = false,
                    verifiedAtMillis = verifiedAtMillis,
                    publishedAtMillis = pubMillis,
                    applyUrl = url,
                    sourceUrl = url
                ),
                nowMillis = nowMillis
            )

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
                    sourceName = "Remotive API (agregador — sem confirmacao oficial)",
                    sourceUrl = url,
                    publishedAtMillis = pubMillis,
                    verifiedAtMillis = verifiedAtMillis,
                    officialOpenConfirmed = false,
                    freshnessStatus = freshness,
                    dedupKey = buildDedupKey(url, company, title)
                )
            )
        }
        return list
    }

    private fun fetchRemotive(nowMillis: Long, companyLookup: Map<String, CompanyProfile>): List<Job> {
        val raw = fetchUrl(REMOTIVE_URL)
        return parseRemotiveJson(raw, nowMillis, companyLookup)
    }

    internal fun parseHimalayasJson(raw: String, nowMillis: Long, companyLookup: Map<String, CompanyProfile>): List<Job> {
        val root = JSONObject(raw)
        val arr = root.optJSONArray("jobs") ?: return emptyList()
        val list = mutableListOf<Job>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            val company = obj.optString("companyName").trim()
            val applyUrl = obj.optString("applicationLink").trim().ifBlank { obj.optString("guid").trim() }
            val sourceGuid = obj.optString("guid").trim().ifBlank { applyUrl }
            if (title.isBlank() || company.isBlank() || !JobFreshnessValidator.isValidHttpUrl(applyUrl)) continue

            val pubEpochSec = obj.optLong("pubDate", 0L)
            val pubMillis = if (pubEpochSec > 0L) pubEpochSec * 1000L else null
            // Himalayas is an aggregator: do NOT set verifiedAtMillis = nowMillis without official ATS confirmation.
            val verifiedAtMillis: Long? = null
            val freshness = JobFreshnessValidator.evaluateFreshness(
                FreshnessCheckInput(
                    sourceKind = JobSourceKind.AGGREGATOR,
                    officialOpenConfirmed = false,
                    isExplicitlyClosed = false,
                    verifiedAtMillis = verifiedAtMillis,
                    publishedAtMillis = pubMillis,
                    applyUrl = applyUrl,
                    sourceUrl = sourceGuid
                ),
                nowMillis = nowMillis
            )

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
                    sourceName = "Himalayas API (agregador — sem confirmacao oficial)",
                    sourceUrl = sourceGuid,
                    publishedAtMillis = pubMillis,
                    verifiedAtMillis = verifiedAtMillis,
                    officialOpenConfirmed = false,
                    freshnessStatus = freshness,
                    dedupKey = buildDedupKey(applyUrl, company, title)
                )
            )
        }
        return list
    }

    private fun fetchHimalayas(nowMillis: Long, companyLookup: Map<String, CompanyProfile>): List<Job> {
        val raw = fetchUrl(HIMALAYAS_URL)
        return parseHimalayasJson(raw, nowMillis, companyLookup)
    }

    internal fun deduplicateJobs(jobs: List<Job>): List<Job> {
        val byKey = linkedMapOf<String, Job>()
        for (job in jobs) {
            val key = job.dedupKey.ifBlank { "${job.company.lowercase()}|${job.title.lowercase()}" }
            val existing = byKey[key]
            if (existing == null) {
                byKey[key] = job
            } else {
                val mergedSources = (existing.additionalSources + existing.sourceName + job.sourceName)
                    .distinct()
                val preferred = if (existing.freshnessStatus == JobFreshnessStatus.ACTIVE_CONFIRMED) existing else job
                byKey[key] = preferred.copy(
                    additionalSources = mergedSources.filter { it != preferred.sourceName }
                )
            }
        }
        return byKey.values.toList()
    }

    internal fun buildDedupKey(url: String, company: String, title: String): String {
        val cleanUrl = url.substringBefore("?").substringBefore("#").trimEnd('/').lowercase()
        val normCompany = company.lowercase().replace(Regex("[^a-z0-9]"), "")
        val normTitle = title.lowercase().replace(Regex("[^a-z0-9]"), "")
        return "$normCompany:$normTitle|${cleanUrl.hashCode()}"
    }

    private fun jsonArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val v = arr.optString(i).trim()
                if (v.isNotBlank()) add(v)
            }
        }
    }

    private fun parseIsoDateMillis(raw: String): Long? {
        if (raw.isBlank() || raw == "null") return null
        return runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: runCatching { LocalDate.parse(raw.take(10)).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
    }

    private fun stripHtml(html: String): String {
        if (html.isBlank()) return ""
        return html
            .replace(Regex("<[^>]+>"), " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&nbsp;", " ")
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
