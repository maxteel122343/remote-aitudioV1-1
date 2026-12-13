package com.example

import com.example.data.network.LiveJobsService
import com.example.data.repository.MatchingEngine
import com.example.model.CandidateProfile
import com.example.model.EligibilityStatus
import com.example.model.Job
import com.example.model.JobFeedbackType
import com.example.model.JobFreshnessStatus
import com.example.model.SearchFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchingEngineTest {

    private fun sampleJob(
        id: String,
        title: String = "Android Kotlin Developer",
        eligibility: String = "Brasil / LATAM",
        regions: List<String> = listOf("Brazil", "LATAM"),
        freshness: JobFreshnessStatus = JobFreshnessStatus.ACTIVE_CONFIRMED,
        seniority: String = "Pleno",
        publishedAt: Long? = 1_760_000_000_000L
    ): Job = Job(
        id = id,
        title = title,
        company = "Acme Remote",
        descriptionSummary = "Remote Kotlin Android Compose role.",
        eligibleRegions = regions,
        eligibilityDisplay = eligibility,
        seniority = seniority,
        skills = listOf("Kotlin", "Jetpack Compose"),
        applyUrl = "https://careers.acme.com/jobs/$id",
        sourceName = "Greenhouse ATS",
        sourceUrl = "https://careers.acme.com/jobs/$id",
        publishedAtMillis = publishedAt,
        verifiedAtMillis = publishedAt,
        officialOpenConfirmed = freshness == JobFreshnessStatus.ACTIVE_CONFIRMED,
        freshnessStatus = freshness
    )

    @Test
    fun `eligibility classifies Brazil LATAM confirmed, unknown as not informed, US only as possible mismatch`() {
        val profile = CandidateProfile(residenceCountry = "Brasil", eligibleCountries = listOf("Brasil", "LATAM"))

        assertEquals(EligibilityStatus.CONFIRMED, MatchingEngine.evaluateEligibility(sampleJob("1"), profile))
        assertEquals(
            EligibilityStatus.NOT_INFORMED,
            MatchingEngine.evaluateEligibility(sampleJob("2", eligibility = "Nao informado", regions = emptyList()), profile)
        )
        assertEquals(
            EligibilityStatus.POSSIBLE_MISMATCH,
            MatchingEngine.evaluateEligibility(sampleJob("3", eligibility = "US Only", regions = listOf("United States only")), profile)
        )
    }

    @Test
    fun `unconfirmed jobs are hidden by default and closed jobs are always hidden`() {
        val jobs = listOf(
            sampleJob("active", freshness = JobFreshnessStatus.ACTIVE_CONFIRMED),
            sampleJob("unconfirmed", freshness = JobFreshnessStatus.UNCONFIRMED),
            sampleJob("closed", freshness = JobFreshnessStatus.CLOSED)
        )
        val profile = CandidateProfile(residenceCountry = "Brasil")

        val defaultList = MatchingEngine.filterAndSort(jobs, SearchFilters(includeUnconfirmed = false), profile, emptyMap())
        assertEquals(listOf("active"), defaultList.map { it.job.id })

        val withUnconfirmed = MatchingEngine.filterAndSort(jobs, SearchFilters(includeUnconfirmed = true), profile, emptyMap())
        assertEquals(listOf("active", "unconfirmed"), withUnconfirmed.map { it.job.id })
    }

    @Test
    fun `unknown seniority or country fields are not silently discarded`() {
        val unknownJob = sampleJob("u1", eligibility = "Nao informado", regions = emptyList(), seniority = "Nao informado")
        val profile = CandidateProfile(residenceCountry = "Brasil")
        val results = MatchingEngine.filterAndSort(
            listOf(unknownJob),
            SearchFilters(eligibleCountry = "Brasil", seniority = "Senior"),
            profile,
            emptyMap()
        )
        assertEquals(1, results.size)
        assertEquals(EligibilityStatus.NOT_INFORMED, results.first().eligibilityStatus)
    }

    @Test
    fun `not interested feedback hides job while relevant boosts ordering`() {
        val j1 = sampleJob("j1", title = "Developer")
        val j2 = sampleJob("j2", title = "Developer")
        val j3 = sampleJob("j3", title = "Developer")
        val profile = CandidateProfile()
        val feedback = mapOf(
            "j1" to JobFeedbackType.NOT_INTERESTED,
            "j3" to JobFeedbackType.RELEVANT
        )
        val results = MatchingEngine.filterAndSort(listOf(j1, j2, j3), SearchFilters(), profile, feedback)
        assertEquals(listOf("j3", "j2"), results.map { it.job.id })
    }

    @Test
    fun `deduplication merges sources and prefers ACTIVE_CONFIRMED`() {
        val unconf = sampleJob("1", freshness = JobFreshnessStatus.UNCONFIRMED).copy(
            sourceName = "Remotive",
            dedupKey = "acme:android|123"
        )
        val conf = sampleJob("2", freshness = JobFreshnessStatus.ACTIVE_CONFIRMED).copy(
            sourceName = "Greenhouse Official",
            dedupKey = "acme:android|123"
        )
        val deduped = LiveJobsService().deduplicateJobs(listOf(unconf, conf))
        assertEquals(1, deduped.size)
        assertEquals(JobFreshnessStatus.ACTIVE_CONFIRMED, deduped.first().freshnessStatus)
        assertTrue(deduped.first().additionalSources.contains("Remotive"))
    }
}
