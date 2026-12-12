package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.CareerHubRepository
import com.example.data.repository.MatchingEngine
import com.example.model.AppNotificationItem
import com.example.model.ApplicationStatus
import com.example.model.CandidateProfile
import com.example.model.CompanyProfile
import com.example.model.Job
import com.example.model.JobApplicationItem
import com.example.model.JobBoard
import com.example.model.JobFeedbackType
import com.example.model.JobFreshnessStatus
import com.example.model.JobMatchEvaluation
import com.example.model.SavedJobItem
import com.example.model.SavedSearchItem
import com.example.model.SearchFilters
import com.example.model.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class CareerHubViewModel(
    private val repository: CareerHubRepository
) : ViewModel() {

    val profile: StateFlow<CandidateProfile> = repository.profileFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), CandidateProfile())

    val savedJobs: StateFlow<List<SavedJobItem>> = repository.savedJobsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedSearches: StateFlow<List<SavedSearchItem>> = repository.savedSearchesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val applications: StateFlow<List<JobApplicationItem>> = repository.applicationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notifications: StateFlow<List<AppNotificationItem>> = repository.notificationsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val jobFeedback: StateFlow<Map<String, JobFeedbackType>> = repository.jobFeedbackFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _liveJobsState = MutableStateFlow<UiState<List<Job>>>(UiState.Loading)
    val liveJobsState: StateFlow<UiState<List<Job>>> = _liveJobsState.asStateFlow()

    private val _filters = MutableStateFlow(SearchFilters())
    val filters: StateFlow<SearchFilters> = _filters.asStateFlow()

    private val _companies = MutableStateFlow<List<CompanyProfile>>(emptyList())
    val companies: StateFlow<List<CompanyProfile>> = _companies.asStateFlow()

    private val _jobBoards = MutableStateFlow<List<JobBoard>>(emptyList())
    val jobBoards: StateFlow<List<JobBoard>> = _jobBoards.asStateFlow()

    private val _pendingExternalApplyJob = MutableStateFlow<Job?>(null)
    val pendingExternalApplyJob: StateFlow<Job?> = _pendingExternalApplyJob.asStateFlow()

    private val _statusBannerMessage = MutableStateFlow<String?>(null)
    val statusBannerMessage: StateFlow<String?> = _statusBannerMessage.asStateFlow()

    val searchResults: StateFlow<List<JobMatchEvaluation>> = combine(
        _liveJobsState,
        _filters,
        profile,
        jobFeedback
    ) { jobsState, currentFilters, candProfile, feedback ->
        val jobs = (jobsState as? UiState.Success)?.data ?: emptyList()
        MatchingEngine.filterAndSort(jobs, currentFilters, candProfile, feedback)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val topRecommendations: StateFlow<List<JobMatchEvaluation>> = combine(
        _liveJobsState,
        profile,
        jobFeedback
    ) { jobsState, candProfile, feedback ->
        val jobs = (jobsState as? UiState.Success)?.data ?: emptyList()
        val activeOnly = jobs.filter { it.freshnessStatus == JobFreshnessStatus.ACTIVE_CONFIRMED }
        MatchingEngine.filterAndSort(
            jobs = activeOnly,
            filters = SearchFilters(includeUnconfirmed = false),
            profile = candProfile,
            feedbackMap = feedback
        ).take(3)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        loadCatalogs()
        refreshLiveJobs()
    }

    private fun loadCatalogs() {
        viewModelScope.launch {
            _companies.value = repository.getCompanies()
            _jobBoards.value = repository.getJobBoards()
        }
    }

    fun refreshLiveJobs() {
        viewModelScope.launch {
            _liveJobsState.value = UiState.Loading
            val res = repository.fetchLiveJobs()
            res.fold(
                onSuccess = { jobs ->
                    _liveJobsState.value = UiState.Success(jobs)
                    repository.evaluateSavedSearchAlerts(
                        liveJobs = jobs,
                        savedSearches = savedSearches.value,
                        profile = profile.value,
                        feedbackMap = jobFeedback.value
                    )
                },
                onFailure = { err ->
                    _liveJobsState.value = UiState.Error(
                        err.localizedMessage ?: "Nao foi possivel conectar as fontes publicas de vagas."
                    )
                }
            )
        }
    }

    fun updateFilters(transform: (SearchFilters) -> SearchFilters) {
        _filters.value = transform(_filters.value)
    }

    fun applyFilterPreset(newFilters: SearchFilters) {
        _filters.value = newFilters
    }

    fun clearFilters() {
        _filters.value = SearchFilters()
    }

    fun findJobById(jobId: String): Job? {
        val live = (_liveJobsState.value as? UiState.Success)?.data?.firstOrNull { it.id == jobId }
        return live ?: savedJobs.value.firstOrNull { it.job.id == jobId }?.job
    }

    fun findCompany(slug: String, fallbackName: String): CompanyProfile? {
        val list = _companies.value
        if (slug.isNotBlank()) {
            list.firstOrNull { it.slug.equals(slug, ignoreCase = true) }?.let { return it }
        }
        val lower = fallbackName.trim().lowercase()
        return list.firstOrNull { it.name.trim().lowercase() == lower }
            ?: list.firstOrNull { lower.isNotBlank() && it.name.trim().lowercase().contains(lower) }
    }

    fun saveProfile(updated: CandidateProfile) {
        viewModelScope.launch {
            repository.saveProfile(updated)
            _statusBannerMessage.value = "Perfil atualizado."
        }
    }

    fun toggleSavedJob(job: Job) {
        viewModelScope.launch {
            val isSaved = savedJobs.value.any { it.job.id == job.id }
            repository.toggleSavedJob(job, isSaved)
            _statusBannerMessage.value = if (isSaved) "Vaga removida das salvas." else "Vaga salva."
        }
    }

    fun saveCurrentSearch(name: String, enableAlerts: Boolean, frequency: String) {
        viewModelScope.launch {
            repository.saveSearch(
                name = name.ifBlank { _filters.value.query.ifBlank { "Minha busca remota" } },
                filters = _filters.value,
                alertsEnabled = enableAlerts,
                frequency = frequency
            )
            _statusBannerMessage.value = if (enableAlerts) {
                "Busca salva com alertas internos ativados."
            } else {
                "Busca salva sem alertas automaticos."
            }
        }
    }

    fun toggleSavedSearchAlert(item: SavedSearchItem, enabled: Boolean, frequency: String) {
        viewModelScope.launch {
            repository.updateSearchAlerts(item, enabled, frequency)
        }
    }

    fun deleteSavedSearch(id: Long) {
        viewModelScope.launch {
            repository.deleteSavedSearch(id)
        }
    }

    fun markExternalApplyOpened(job: Job) {
        _pendingExternalApplyJob.value = job
    }

    fun dismissExternalApplyPrompt() {
        _pendingExternalApplyJob.value = null
    }

    fun registerApplicationFromJob(job: Job, status: ApplicationStatus, notes: String = "") {
        viewModelScope.launch {
            val existing = applications.value.firstOrNull { it.jobId == job.id }
            val item = existing?.copy(
                status = status,
                notes = if (notes.isNotBlank()) notes else existing.notes
            ) ?: JobApplicationItem(
                jobId = job.id,
                jobTitle = job.title,
                company = job.company,
                applyUrl = job.applyUrl,
                sourceName = job.sourceName,
                status = status,
                notes = notes
            )
            repository.upsertApplication(item)
            _pendingExternalApplyJob.value = null
            _statusBannerMessage.value = "Candidatura registrada como '${status.labelPt}'."
        }
    }

    fun updateApplication(item: JobApplicationItem) {
        viewModelScope.launch {
            repository.upsertApplication(item)
            _statusBannerMessage.value = "Candidatura atualizada."
        }
    }

    fun deleteApplication(id: Long) {
        viewModelScope.launch {
            repository.deleteApplication(id)
            _statusBannerMessage.value = "Candidatura removida."
        }
    }

    fun completeOrDismissNextAction(item: JobApplicationItem, completed: Boolean, dismiss: Boolean = false) {
        viewModelScope.launch {
            val updated = if (dismiss) {
                item.copy(nextAction = "", nextActionDone = false)
            } else {
                item.copy(nextActionDone = completed)
            }
            repository.upsertApplication(updated)
        }
    }

    fun submitJobFeedback(jobId: String, type: JobFeedbackType) {
        viewModelScope.launch {
            repository.submitJobFeedback(jobId, type)
            val msg = when (type) {
                JobFeedbackType.RELEVANT -> "Vaga marcada como relevante para ordenar seus resultados."
                JobFeedbackType.NOT_INTERESTED -> "Vaga ocultada dos resultados atuais."
                JobFeedbackType.INCORRECT_DATA -> "Registro de informacao incorreta salvo localmente."
            }
            _statusBannerMessage.value = msg
        }
    }

    fun markNotificationRead(id: Long) {
        viewModelScope.launch { repository.markNotificationRead(id) }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch { repository.markAllNotificationsRead() }
    }

    suspend fun exportLocalDataJson(): String = repository.exportLocalDataSnapshot()

    fun deleteAllUserData() {
        viewModelScope.launch {
            repository.deleteAllUserData()
            _statusBannerMessage.value = "Todos os dados locais foram apagados."
        }
    }

    fun clearStatusBanner() {
        _statusBannerMessage.value = null
    }
}
