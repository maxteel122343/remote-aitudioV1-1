package com.example.ui.viewmodel

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.ai.AiChatMessage
import com.example.data.ai.AiInterviewFeedback
import com.example.data.ai.AiReflectionResponse
import com.example.data.ai.AiRepository
import com.example.data.ai.AiResumeSuggestion
import com.example.data.repository.AuthRequiredException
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
    val isGenerating: Boolean = false,
    val errorMessage: String? = null
)

class AssistantViewModel(
    private val repository: CareerHubRepository,
    private val aiRepository: AiRepository,
    private val resumeFileManager: ResumeFileManager
) : ViewModel() {

    val aiStatusNotice: String = aiRepository.statusNotice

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

    private val _isSuggestionsLoading = MutableStateFlow(false)
    val isSuggestionsLoading: StateFlow<Boolean> = _isSuggestionsLoading.asStateFlow()

    private val _suggestionsError = MutableStateFlow<String?>(null)
    val suggestionsError: StateFlow<String?> = _suggestionsError.asStateFlow()

    private val _reflectionResult = MutableStateFlow<AiReflectionResponse?>(null)
    val reflectionResult: StateFlow<AiReflectionResponse?> = _reflectionResult.asStateFlow()

    private val _isReflectionLoading = MutableStateFlow(false)
    val isReflectionLoading: StateFlow<Boolean> = _isReflectionLoading.asStateFlow()

    private val _reflectionError = MutableStateFlow<String?>(null)
    val reflectionError: StateFlow<String?> = _reflectionError.asStateFlow()

    private val _authRequiredEvent = MutableStateFlow(false)
    val authRequiredEvent: StateFlow<Boolean> = _authRequiredEvent.asStateFlow()

    private val _actionErrorMessage = MutableStateFlow<String?>(null)
    val actionErrorMessage: StateFlow<String?> = _actionErrorMessage.asStateFlow()

    fun consumeAuthRequiredEvent() {
        _authRequiredEvent.value = false
    }

    fun clearActionError() {
        _actionErrorMessage.value = null
    }

    private fun handlePersistFailure(err: Throwable) {
        if (err is AuthRequiredException) {
            _authRequiredEvent.value = true
        }
        _actionErrorMessage.value = err.localizedMessage ?: "Falha ao salvar alteracao."
    }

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
            aiRepository.answerCareerQuestion(
                question = prompt,
                profile = profile,
                focusedJob = focusedJob,
                availableJobs = availableJobs,
                consentGranted = profile.aiConsentGranted
            ).fold(
                onSuccess = { reply -> _messages.value = _messages.value + reply },
                onFailure = { err ->
                    _messages.value = _messages.value + AiChatMessage(
                        id = "err_${System.currentTimeMillis()}",
                        isUser = false,
                        text = err.localizedMessage ?: "Falha ao consultar o servico de IA. Tente novamente.",
                        isError = true
                    )
                }
            )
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
                isGenerating = true,
                errorMessage = null
            )
            aiRepository.generateInterviewQuestion(
                job = job,
                profile = profile,
                mode = mode,
                turnIndex = 0,
                consentGranted = profile.aiConsentGranted
            ).fold(
                onSuccess = { q ->
                    _interviewState.value = _interviewState.value.copy(
                        currentQuestion = q,
                        isGenerating = false,
                        errorMessage = null
                    )
                },
                onFailure = { err ->
                    _interviewState.value = _interviewState.value.copy(
                        isActive = false,
                        isGenerating = false,
                        errorMessage = err.localizedMessage ?: "Nao foi possivel gerar pergunta de entrevista."
                    )
                }
            )
        }
    }

    fun submitInterviewAnswer(answer: String, profile: CandidateProfile) {
        val current = _interviewState.value
        val job = current.selectedJob ?: return
        if (answer.isBlank()) return
        viewModelScope.launch {
            _interviewState.value = current.copy(isGenerating = true, errorMessage = null)
            val fbRes = aiRepository.evaluateInterviewAnswer(
                job = job,
                question = current.currentQuestion,
                answer = answer,
                mode = current.mode,
                consentGranted = profile.aiConsentGranted
            )
            fbRes.fold(
                onSuccess = { fb ->
                    val turn = InterviewTurn(
                        question = current.currentQuestion,
                        answer = answer.trim(),
                        feedback = "${fb.clarityNote} ${fb.requirementAlignmentNote}"
                    )
                    val updatedTurns = current.turns + turn
                    val nextQ = aiRepository.generateInterviewQuestion(
                        job = job,
                        profile = profile,
                        mode = current.mode,
                        turnIndex = updatedTurns.size,
                        consentGranted = profile.aiConsentGranted
                    )
                    nextQ.fold(
                        onSuccess = { q ->
                            _interviewState.value = current.copy(
                                turns = updatedTurns,
                                lastFeedback = fb,
                                currentQuestion = q,
                                isGenerating = false,
                                errorMessage = null
                            )
                        },
                        onFailure = { err ->
                            _interviewState.value = current.copy(
                                turns = updatedTurns,
                                lastFeedback = fb,
                                isGenerating = false,
                                errorMessage = err.localizedMessage ?: "Falha ao gerar proxima pergunta."
                            )
                        }
                    )
                },
                onFailure = { err ->
                    _interviewState.value = current.copy(
                        isGenerating = false,
                        errorMessage = err.localizedMessage ?: "Falha ao avaliar resposta."
                    )
                }
            )
        }
    }

    fun skipInterviewQuestion(profile: CandidateProfile) {
        val current = _interviewState.value
        val job = current.selectedJob ?: return
        viewModelScope.launch {
            _interviewState.value = current.copy(isGenerating = true, errorMessage = null)
            val turn = InterviewTurn(question = current.currentQuestion, skipped = true)
            val updatedTurns = current.turns + turn
            aiRepository.generateInterviewQuestion(
                job = job,
                profile = profile,
                mode = current.mode,
                turnIndex = updatedTurns.size,
                consentGranted = profile.aiConsentGranted
            ).fold(
                onSuccess = { nextQ ->
                    _interviewState.value = current.copy(
                        turns = updatedTurns,
                        lastFeedback = null,
                        currentQuestion = nextQ,
                        isGenerating = false,
                        errorMessage = null
                    )
                },
                onFailure = { err ->
                    _interviewState.value = current.copy(
                        turns = updatedTurns,
                        lastFeedback = null,
                        isGenerating = false,
                        errorMessage = err.localizedMessage ?: "Falha ao carregar proxima pergunta."
                    )
                }
            )
        }
    }

    fun finishInterviewPractice(consentGranted: Boolean) {
        val current = _interviewState.value
        val job = current.selectedJob ?: return
        viewModelScope.launch {
            _interviewState.value = current.copy(isGenerating = true, errorMessage = null)
            aiRepository.summarizeInterviewSession(
                job = job,
                turns = current.turns,
                consentGranted = consentGranted
            ).fold(
                onSuccess = { summary ->
                    _interviewState.value = current.copy(
                        isActive = false,
                        isFinished = true,
                        finalSummary = summary,
                        isGenerating = false,
                        errorMessage = null
                    )
                },
                onFailure = { err ->
                    _interviewState.value = current.copy(
                        isGenerating = false,
                        errorMessage = err.localizedMessage ?: "Falha ao gerar resumo da sessao."
                    )
                }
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
            ).onFailure { handlePersistFailure(it) }
        }
    }

    fun resetInterviewPractice() {
        _interviewState.value = InterviewPracticeUiState()
    }

    fun deleteInterviewSession(id: Long) {
        viewModelScope.launch {
            repository.deleteInterviewSession(id).onFailure { handlePersistFailure(it) }
        }
    }

    fun importResumeUri(uri: Uri, consentGranted: Boolean) {
        viewModelScope.launch {
            _uploadState.value = ResumeProcessingState.PROCESSING
            _uploadMessage.value = null
            val extracted = resumeFileManager.importResumeFile(uri)
            if (extracted.state == ResumeProcessingState.INVALID_FORMAT || extracted.state == ResumeProcessingState.RECOVERABLE_ERROR) {
                _uploadState.value = extracted.state
                _uploadMessage.value = extracted.errorDetail
                return@launch
            }
            repository.uploadAndInsertResumeDocument(
                fileName = extracted.fileName,
                format = extracted.format,
                mimeType = extracted.mimeType,
                fileSizeBytes = extracted.fileSizeBytes,
                rawBytes = extracted.rawBytes,
                extractedText = extracted.extractedText,
                state = extracted.state,
                errorDetail = extracted.errorDetail,
                consentGranted = consentGranted
            ).fold(
                onSuccess = { docId ->
                    _uploadState.value = extracted.state
                    _uploadMessage.value = extracted.errorDetail.ifBlank { null }
                    _lastImportedDocId.value = docId
                },
                onFailure = { err ->
                    _uploadState.value = ResumeProcessingState.RECOVERABLE_ERROR
                    _uploadMessage.value = err.localizedMessage ?: "Falha ao enviar arquivo para o armazenamento privado."
                    if (err is AuthRequiredException) {
                        _authRequiredEvent.value = true
                    }
                }
            )
        }
    }

    suspend fun getSignedResumeUrl(storagePath: String): Result<String> =
        repository.getSignedResumeUrl(storagePath)

    fun createManualResumeDocument(title: String, pastedText: String, onCreated: (Long) -> Unit = {}) {
        if (pastedText.isBlank()) return
        viewModelScope.launch {
            repository.uploadAndInsertResumeDocument(
                fileName = title.ifBlank { "Curriculo colado manualmente" },
                format = "TEXTO",
                mimeType = "",
                fileSizeBytes = pastedText.toByteArray().size.toLong(),
                rawBytes = null,
                extractedText = pastedText.trim(),
                state = ResumeProcessingState.NEEDS_REVIEW,
                consentGranted = false
            ).fold(
                onSuccess = { createdId ->
                    _lastImportedDocId.value = createdId
                    _uploadState.value = ResumeProcessingState.NEEDS_REVIEW
                    onCreated(createdId)
                },
                onFailure = { handlePersistFailure(it) }
            )
        }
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
            repository.upsertResumeVersion(version).onFailure { handlePersistFailure(it) }
        }
    }

    fun createResumeVersionAndThen(version: ResumeVersionItem, onCreated: (Long) -> Unit) {
        viewModelScope.launch {
            repository.upsertResumeVersion(version).fold(
                onSuccess = { newId -> onCreated(newId) },
                onFailure = { handlePersistFailure(it) }
            )
        }
    }

    fun deleteResumeDocument(item: ResumeDocumentItem) {
        viewModelScope.launch {
            repository.deleteResumeDocument(item).onFailure { handlePersistFailure(it) }
        }
    }

    fun deleteResumeVersion(id: Long) {
        viewModelScope.launch {
            repository.deleteResumeVersion(id).onFailure { handlePersistFailure(it) }
        }
    }

    fun requestResumeSuggestions(
        sections: ResumeSections,
        targetJob: Job?,
        profile: CandidateProfile,
        language: ResumeLanguage
    ) {
        viewModelScope.launch {
            _isSuggestionsLoading.value = true
            _suggestionsError.value = null
            aiRepository.generateResumeSuggestions(
                sections = sections,
                targetJob = targetJob,
                profile = profile,
                language = language,
                consentGranted = profile.aiConsentGranted
            ).fold(
                onSuccess = { _resumeSuggestions.value = it },
                onFailure = { err ->
                    _suggestionsError.value = err.localizedMessage ?: "Nao foi possivel gerar sugestoes."
                }
            )
            _isSuggestionsLoading.value = false
        }
    }

    fun clearResumeSuggestions() {
        _resumeSuggestions.value = emptyList()
        _suggestionsError.value = null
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
            _reflectionError.value = null
            aiRepository.generatePostApplicationReflection(
                application = application,
                job = job,
                profile = profile,
                consentGranted = profile.aiConsentGranted
            ).fold(
                onSuccess = { _reflectionResult.value = it },
                onFailure = { err ->
                    _reflectionError.value = err.localizedMessage ?: "Falha ao gerar reflexao contextual."
                }
            )
            _isReflectionLoading.value = false
        }
    }

    fun clearReflection() {
        _reflectionResult.value = null
        _reflectionError.value = null
    }
}
