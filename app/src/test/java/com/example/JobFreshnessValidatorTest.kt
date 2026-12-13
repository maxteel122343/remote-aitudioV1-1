package com.example

import com.example.data.network.FreshnessCheckInput
import com.example.data.network.JobFreshnessValidator
import com.example.data.network.JobSourceKind
import com.example.data.network.LiveJobsService
import com.example.model.JobFreshnessStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class JobFreshnessValidatorTest {

    private val nowMillis = Instant.parse("2026-12-10T12:00:00Z").toEpochMilli()
    private val oneDayMs = 24L * 60L * 60L * 1000L

    @Test
    fun `missing verifiedAtMillis returns UNCONFIRMED even for official ATS`() {
        val result = JobFreshnessValidator.evaluateFreshness(
            FreshnessCheckInput(
                sourceKind = JobSourceKind.OFFICIAL_ATS,
                officialOpenConfirmed = true,
                isExplicitlyClosed = false,
                verifiedAtMillis = null,
                publishedAtMillis = nowMillis - oneDayMs,
                applyUrl = "https://boards.greenhouse.io/acme/jobs/123",
                sourceUrl = "https://boards.greenhouse.io/acme/jobs/123"
            ),
            nowMillis = nowMillis
        )
        assertEquals(JobFreshnessStatus.UNCONFIRMED, result)
    }

    @Test
    fun `missing publishedAtMillis does not break and respects verifiedAtMillis rule`() {
        val result = JobFreshnessValidator.evaluateFreshness(
            FreshnessCheckInput(
                sourceKind = JobSourceKind.OFFICIAL_ATS,
                officialOpenConfirmed = true,
                isExplicitlyClosed = false,
                verifiedAtMillis = nowMillis - 2 * oneDayMs,
                publishedAtMillis = null,
                applyUrl = "https://jobs.lever.co/acme/abc",
                sourceUrl = "https://jobs.lever.co/acme/abc"
            ),
            nowMillis = nowMillis
        )
        assertEquals(JobFreshnessStatus.ACTIVE_CONFIRMED, result)
    }

    @Test
    fun `stale verification older than 7 days returns UNCONFIRMED`() {
        val result = JobFreshnessValidator.evaluateFreshness(
            FreshnessCheckInput(
                sourceKind = JobSourceKind.OFFICIAL_ATS,
                officialOpenConfirmed = true,
                isExplicitlyClosed = false,
                verifiedAtMillis = nowMillis - 8 * oneDayMs,
                publishedAtMillis = nowMillis - 8 * oneDayMs,
                applyUrl = "https://boards.greenhouse.io/acme/jobs/123",
                sourceUrl = "https://boards.greenhouse.io/acme/jobs/123"
            ),
            nowMillis = nowMillis
        )
        assertEquals(JobFreshnessStatus.UNCONFIRMED, result)
    }

    @Test
    fun `future verifiedAtMillis beyond clock skew returns UNCONFIRMED`() {
        val result = JobFreshnessValidator.evaluateFreshness(
            FreshnessCheckInput(
                sourceKind = JobSourceKind.OFFICIAL_ATS,
                officialOpenConfirmed = true,
                isExplicitlyClosed = false,
                verifiedAtMillis = nowMillis + 2 * oneDayMs,
                publishedAtMillis = nowMillis,
                applyUrl = "https://boards.greenhouse.io/acme/jobs/123",
                sourceUrl = "https://boards.greenhouse.io/acme/jobs/123"
            ),
            nowMillis = nowMillis
        )
        assertEquals(JobFreshnessStatus.UNCONFIRMED, result)
    }

    @Test
    fun `invalid or unsafe URLs return UNCONFIRMED and fail isValidHttpUrl`() {
        assertFalse(JobFreshnessValidator.isValidHttpUrl(""))
        assertFalse(JobFreshnessValidator.isValidHttpUrl("ftp://acme.com/job"))
        assertFalse(JobFreshnessValidator.isValidHttpUrl("javascript:alert(1)"))
        assertFalse(JobFreshnessValidator.isValidHttpUrl("https://localhost"))
        assertTrue(JobFreshnessValidator.isValidHttpUrl("https://careers.acme.com/jobs/1"))

        val result = JobFreshnessValidator.evaluateFreshness(
            FreshnessCheckInput(
                sourceKind = JobSourceKind.OFFICIAL_ATS,
                officialOpenConfirmed = true,
                isExplicitlyClosed = false,
                verifiedAtMillis = nowMillis - oneDayMs,
                publishedAtMillis = nowMillis - oneDayMs,
                applyUrl = "javascript:alert(1)",
                sourceUrl = "https://careers.acme.com"
            ),
            nowMillis = nowMillis
        )
        assertEquals(JobFreshnessStatus.UNCONFIRMED, result)
    }

    @Test
    fun `aggregator without official confirmation is NEVER ACTIVE_CONFIRMED even if recent`() {
        val result = JobFreshnessValidator.evaluateFreshness(
            FreshnessCheckInput(
                sourceKind = JobSourceKind.AGGREGATOR,
                officialOpenConfirmed = false,
                isExplicitlyClosed = false,
                verifiedAtMillis = nowMillis,
                publishedAtMillis = nowMillis,
                applyUrl = "https://remotive.com/remote-jobs/123",
                sourceUrl = "https://remotive.com/remote-jobs/123"
            ),
            nowMillis = nowMillis
        )
        assertEquals(JobFreshnessStatus.UNCONFIRMED, result)
    }

    @Test
    fun `explicitly closed job returns CLOSED`() {
        val result = JobFreshnessValidator.evaluateFreshness(
            FreshnessCheckInput(
                sourceKind = JobSourceKind.OFFICIAL_ATS,
                officialOpenConfirmed = true,
                isExplicitlyClosed = true,
                verifiedAtMillis = nowMillis,
                publishedAtMillis = nowMillis,
                applyUrl = "https://boards.greenhouse.io/acme/jobs/123",
                sourceUrl = "https://boards.greenhouse.io/acme/jobs/123"
            ),
            nowMillis = nowMillis
        )
        assertEquals(JobFreshnessStatus.CLOSED, result)
    }

    @Test
    fun `remotive parser leaves verifiedAtMillis null and marks jobs UNCONFIRMED`() {
        val json = """
            {
              "jobs": [
                {
                  "id": 999,
                  "title": "Android Engineer",
                  "company_name": "ExampleCorp",
                  "url": "https://remotive.com/remote-jobs/android-999",
                  "publication_date": "2026-12-10T10:00:00Z",
                  "candidate_required_location": "Worldwide",
                  "tags": ["Kotlin", "Android"],
                  "description": "<p>Build Android apps in Kotlin.</p>"
                },
                {
                  "id": 1000,
                  "title": "Invalid Url Role",
                  "company_name": "BadCorp",
                  "url": "javascript:void(0)",
                  "publication_date": "2026-12-10T10:00:00Z"
                }
              ]
            }
        """.trimIndent()
        val parsed = LiveJobsService().parseRemotiveJson(json, nowMillis, emptyMap())
        assertEquals(1, parsed.size)
        val job = parsed.first()
        assertNull(job.verifiedAtMillis)
        assertFalse(job.officialOpenConfirmed)
        assertEquals(JobFreshnessStatus.UNCONFIRMED, job.freshnessStatus)
    }

    @Test
    fun `himalayas parser leaves verifiedAtMillis null and marks jobs UNCONFIRMED`() {
        val epochSec = (nowMillis - oneDayMs) / 1000L
        val json = """
            {
              "jobs": [
                {
                  "title": "Kotlin Backend Developer",
                  "companyName": "CloudCo",
                  "applicationLink": "https://himalayas.app/jobs/kotlin-backend",
                  "guid": "https://himalayas.app/jobs/kotlin-backend",
                  "pubDate": $epochSec,
                  "locationRestrictions": ["Brazil", "LATAM"],
                  "description": "Remote Kotlin role"
                }
              ]
            }
        """.trimIndent()
        val parsed = LiveJobsService().parseHimalayasJson(json, nowMillis, emptyMap())
        assertEquals(1, parsed.size)
        val job = parsed.first()
        assertNull(job.verifiedAtMillis)
        assertFalse(job.officialOpenConfirmed)
        assertEquals(JobFreshnessStatus.UNCONFIRMED, job.freshnessStatus)
    }
}
