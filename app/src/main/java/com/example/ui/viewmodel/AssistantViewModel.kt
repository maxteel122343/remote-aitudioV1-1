package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AI_FIREBASE_NOTICE
import com.example.data.ai.AiChatMessage
import com.example.data.ai.AiInterviewFeedback
import com.example.data.ai.AiReflectionResponse
import com.example.data.ai.AiRepository
import com.example.data.ai.AiResumeSuggestion
import com.example.data.repository.CareerHubRepository
import com.example.data.resume.ResumeFileManager
import com.example.model.CandidateProfile
import com.example.model.InterviewPracticeMode
import com.example.model.InterviewPracticeSessionItem
import com.example.model.InterviewTurn
import com.example.model.Job
import com.example.model.JobApplicationItem
import com.example.model.ResumeDocumentItem
import com.example.model.ResumeLanguage
import com.example.model.ResumeProcessingState
import com.example.model.ResumeSections
import com.example.model.ResumeVersionItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class InterviewPracticeUiState(
    val selectedJob: Job? = null,
    val mode: InterviewPracticeMode = InterviewPracticeMode.JOB_QUESTIONS,
    val isActive: Boolean = false,
    val currentQuestion: String = "",
    val lastFeedback: AiInterviewFeedback? = null,
    val turns: List<InterviewTurn> = emptyList(),
    val isFinished: Boolean = false,
    val finalSummary: String = "",
    val isGenerating: Boolean = false
)

class AssistantViewModel(
    private val repository: CareerHubRepository,
    private val aiRepository: AiRepository,
    private val resumeFileManager: ResumeFileManager
) : ViewModel() {

    val resumeDocuments: StateFlow<List<ResumeDocumentItem>> = repository.resumeDocumentsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val resumeVersions: StateFlow<List<ResumeVersionItem>> = repository.resumeVersionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedInterviewSessions: StateFlow<List<InterviewPracticeSessionItem>> = repository.interviewSessionsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _messages = MutableStateFlow<List<AiChatMessage>>(emptyList())
    val messages: StateFlow<List<AiChatMessage>> = _messages.asStateFlow()

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()

    private val _interviewState = MutableStateFlow(InterviewPracticeUiState())
    val interviewState: StateFlow<InterviewPracticeUiState> = _interviewState.asStateFlow()

    private val _uploadState = MutableStateFlow<ResumeProcessingState>(ResumeProcessingState.WAITING_UPLOAD)
    val uploadState: StateFlow<ResumeProcessingState> = _uploadState.asStateFlow()

    private val _uploadMessage = MutableStateFlow<String?>(null)
    val uploadMessage: StateFlow<String?> = _uploadMessage.asStateFlow()

    private val _lastImportedDocId = MutableStateFlow<Long?>(null)
    val lastImportedDocId: StateFlow<Long?> = _lastImportedDocId.asStateFlow()

    private val _resumeSuggestions = MutableStateFlow<List<AiResumeSuggestion>>(emptyList())
    val resumeSuggestions: StateFlow<List<AiResumeSuggestion>> = _resumeSuggestions.asStateFlow()

    private val _reflectionResult = MutableStateFlow<AiReflectionResponse?>(null)
    val reflectionResult: StateFlow<AiReflectionResponse?> = _reflectionResult.asStateFlow()

    private val _isReflectionLoading = MutableStateFlow(false)
    val isReflectionLoading: StateFlow<Boolean> = _isReflectionLoading.asStateFlow()

    fun sendChatMessage(
        prompt: String,
        profile: CandidateProfile,
        focusedJob: Job?,
        availableJobs: List<Job>
    ) {
        if (prompt.isBlank()) return
        val userMsg = AiChatMessage(
            id = "u_${System.currentTimeMillis()}",
            isUser = true,
            text = prompt.trim()
        )
        _messages.value = _messages.value + userMsg
        viewModelScope.launch {
            _isChatLoading.value = true
            val reply = aiRepository.answerCareerQuestion(prompt, profile, focusedJob, availableJobs)
            _messages.value = _messages.value + reply
            _isChatLoading.value = false
        }
    }

    fun clearChatHistory() {
        _messages.value = emptyList()
    }

    fun startInterviewPractice(job: Job, profile: CandidateProfile, mode: InterviewPracticeMode) {
        viewModelScope.launch {
            _interviewState.value = InterviewPracticeUiState(
                selectedJob = job,
                mode = mode,
                isActive = true,
                isGenerating = true
            )
            val q = aiRepository.generateInterviewQuestion(job, profile, mode, 0)
            _interviewState.value = _interviewState.value.copy(
                currentQuestion = q,
                isGenerating = false
            )
        }
    }

    fun submitInterviewAnswer(answer: String, profile: CandidateProfile) {
        val current = _interviewState.value
        val job = current.selectedJob ?: return
        if (answer.isBlank()) return
        viewModelScope.launch {
            _interviewState.value = current.copy(isGenerating = true)
            val fb = aiRepository.evaluateInterviewAnswer(job, current.currentQuestion, answer, current.mode)
            val turn = InterviewTurn(
                question = current.currentQuestion,
                answer = answer.trim(),
                feedback = "${fb.clarityNote} ${fb.requirementAlignmentNote}"
            )
            val updatedTurns = current.turns + turn
            val nextQ = aiRepository.generateInterviewQuestion(job, profile, current.mode, updatedTurns.size)
            _interviewState.value = current.copy(
                turns = updatedTurns,
                lastFeedback = fb,
                currentQuestion = nextQ,
                isGenerating = false
            )
        }
    }

    fun skipInterviewQuestion(profile: CandidateProfile) {
        val current = _interviewState.value
        val job = current.selectedJob ?: return
        viewModelScope.launch {
            _interviewState.value = current.copy(isGenerating = true)
            val turn = InterviewTurn(question = current.currentQuestion, skipped = true)
            val updatedTurns = current.turns + turn
            val nextQ = aiRepository.generateInterviewQuestion(job, profile, current.mode, updatedTurns.size)
            _interviewState.value = current.copy(
                turns = updatedTurns,
                lastFeedback = null,
                currentQuestion = nextQ,
                isGenerating = false
            )
        }
    }

    fun finishInterviewPractice() {
        val current = _interviewState.value
        val job = current.selectedJob ?: return
        viewModelScope.launch {
            _interviewState.value = current.copy(isGenerating = true)
            val summary = aiRepository.summarizeInterviewSession(job, current.turns)
            _interviewState.value = current.copy(
                isActive = false,
                isFinished = true,
                finalSummary = summary,
                isGenerating = false
            )
        }
    }

    fun saveCompletedInterviewSession() {
        val current = _interviewState.value
        val job = current.selectedJob ?: return
        viewModelScope.launch {
            repository.saveInterviewSession(
                InterviewPracticeSessionItem(
                    jobId = job.id,
                    jobTitle = job.title,
                    company = job.company,
                    mode = current.mode,
                    turns = current.turns,
                    summary = current.finalSummary,
                    savedAtMillis = System.currentTimeMillis()
                )
            )
        }
    }

    fun resetInterviewPractice() {
        _interviewState.value = InterviewPracticeUiState()
    }

    fun deleteInterviewSession(id: Long) {
        viewModelScope.launch { repository.deleteInterviewSession(id) }
    }

    fun importResumeUri(uri: Uri) {
        viewModelScope.launch {
            _uploadState.value = ResumeProcessingState.PROCESSING
            _uploadMessage.value = null
            val extracted = resumeFileManager.importResumeFile(uri)
            _uploadState.value = extracted.state
            _uploadMessage.value = extracted.errorDetail.ifBlank { null }
            val docId = repository.insertResumeDocument(
                fileName = extracted.fileName,
                format = extracted.format,
                extractedText = extracted.extractedText,
                state = extracted.state,
                errorDetail = extracted.errorDetail
            )
            _lastImportedDocId.value = docId
        }
    }

    fun createManualResumeDocument(title: String, pastedText: String): Long? {
        if (pastedText.isBlank()) return null
        var createdId: Long? = null
        viewModelScope.launch {
            createdId = repository.insertResumeDocument(
                fileName = title.ifBlank { "Curriculo colado manualmente" },
                format = "TEXTO",
                extractedText = pastedText.trim(),
                state = ResumeProcessingState.NEEDS_REVIEW
            )
            _lastImportedDocId.value = createdId
            _uploadState.value = ResumeProcessingState.NEEDS_REVIEW
        }
        return createdId
    }

    fun clearUploadStatus() {
        _uploadState.value = ResumeProcessingState.WAITING_UPLOAD
        _uploadMessage.value = null
        _lastImportedDocId.value = null
    }

    fun parseToSections(rawText: String, fallbackName: String): ResumeSections =
        resumeFileManager.parseExtractedTextToSections(rawText, fallbackName)

    fun saveResumeVersion(version: ResumeVersionItem) {
        viewModelScope.launch {
            repository.upsertResumeVersion(version)
        }
    }

    fun createResumeVersionAndThen(version: ResumeVersionItem, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            val newId = repository.upsertResumeVersion(version)
            onCreated(newId)
        }
    }

    fun deleteResumeDocument(id: Long) {
        viewModelScope.launch { repository.deleteResumeDocument(id) }
    }

    fun deleteResumeVersion(id: Long) {
        viewModelScope.launch { repository.deleteResumeVersion(id) }
    }

    fun requestResumeSuggestions(
        sections: ResumeSections,
        targetJob: Job?,
        profile: CandidateProfile,
        language: ResumeLanguage
    ) {
        viewModelScope.launch {
            _resumeSuggestions.value = aiRepository.generateResumeSuggestions(sections, targetJob, profile, language)
        }
    }

    fun clearResumeSuggestions() {
        _resumeSuggestions.value = emptyList()
    }

    suspend fun exportPdfToUri(uri: Uri, sections: ResumeSections): Result<Unit> =
        resumeFileManager.exportPdfToUri(uri, sections)

    suspend fun exportDocxToUri(uri: Uri, sections: ResumeSections): Result<Unit> =
        resumeFileManager.exportDocxToUri(uri, sections)

    suspend fun exportPdfToCacheFile(name: String, sections: ResumeSections): Result<File> =
        resumeFileManager.exportPdfToCacheFile(name, sections)

    suspend fun exportDocxToCacheFile(name: String, sections: ResumeSections): Result<File> =
        resumeFileManager.exportDocxToCacheFile(name, sections)

    fun generateApplicationReflection(
        application: JobApplicationItem,
        job: Job?,
        profile: CandidateProfile
    ) {
        viewModelScope.launch {
            _isReflectionLoading.value = true
            _reflectionResult.value = aiRepository.generatePostApplicationReflection(application, job, profile)
            _isReflectionLoading.value = false
        }
    }

    fun clearReflection() {
        _reflectionResult.value = null
    }

    val firebaseNoticeText: String = AI_FIREBASE_NOTICE
}
