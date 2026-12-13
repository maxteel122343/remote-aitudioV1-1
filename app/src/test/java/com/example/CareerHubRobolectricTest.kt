package com.example

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.WorkersAiRepository
import com.example.data.resume.ResumeFileManager
import com.example.model.CandidateProfile
import com.example.model.ResumeSections
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.zip.ZipInputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CareerHubRobolectricTest {

    @Test
    fun `manifest disables Android allowBackup for PII protection`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val flags = context.applicationInfo.flags
        assertEquals(0, flags and ApplicationInfo.FLAG_ALLOW_BACKUP)
    }

    @Test
    fun `resume manager exports valid PDF and DOCX cache files without overwriting data`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = ResumeFileManager(context)
        val sections = ResumeSections(
            fullName = "Ana Silva",
            headline = "Android Kotlin Developer",
            summary = "5 anos com Kotlin e Compose.",
            skills = "Kotlin, Jetpack Compose, SQL"
        )

        val pdfFile = manager.exportPdfToCacheFile("test_cv", sections).getOrThrow()
        assertTrue(pdfFile.exists() && pdfFile.length() > 100)
        val pdfText = pdfFile.readText(Charsets.ISO_8859_1)
        assertTrue(pdfText.startsWith("%PDF-1.4"))
        assertTrue(pdfText.contains("Ana Silva"))

        val docxFile = manager.exportDocxToCacheFile("test_cv", sections).getOrThrow()
        assertTrue(docxFile.exists() && docxFile.length() > 100)
        val entries = mutableListOf<String>()
        ZipInputStream(docxFile.inputStream()).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                entries.add(e.name)
                e = zis.nextEntry
            }
        }
        assertTrue(entries.contains("word/document.xml"))
    }

    @Test
    fun `workers ai repository enforces explicit consent and fails explicitly when unconfigured`() = runTest {
        val repo = WorkersAiRepository(endpointBaseUrl = "")
        assertFalse(repo.isConfigured)

        val noConsent = repo.answerCareerQuestion(
            question = "Tem vagas Kotlin?",
            profile = CandidateProfile(),
            focusedJob = null,
            availableJobs = emptyList(),
            consentGranted = false
        )
        assertTrue(noConsent.isFailure)
        assertTrue(noConsent.exceptionOrNull()?.message?.contains("Consentimento", ignoreCase = true) == true)

        val unconfigured = repo.answerCareerQuestion(
            question = "Tem vagas Kotlin?",
            profile = CandidateProfile(),
            focusedJob = null,
            availableJobs = emptyList(),
            consentGranted = true
        )
        assertTrue(unconfigured.isFailure)
        assertTrue(unconfigured.exceptionOrNull()?.message?.contains("AI_ENDPOINT_URL", ignoreCase = true) == true)
    }
}
