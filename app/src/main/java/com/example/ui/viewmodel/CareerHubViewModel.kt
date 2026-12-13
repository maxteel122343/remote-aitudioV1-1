package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.AuthRequiredException
import com.example.data.repository.CareerHubRepository
import com.example.data.repository.MatchingEngine
import com.example.data.supabase.SignUpResult
import com.example.data.supabase.SupabaseSession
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

    val isSupabaseConfigured: Boolean = repository.isSupabaseConfigured

    val authSession: StateFlow<SupabaseSession?> = repository.authSessionFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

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

    private val _showAuthSheet = MutableStateFlow(false)
    val showAuthSheet: StateFlow<Boolean> = _showAuthSheet.asStateFlow()

    private val _authLoading = MutableStateFlow(false)
    val authLoading: StateFlow<Boolean> = _authLoading.asStateFlow()

    private val _authMessage = MutableStateFlow<String?>(null)
    val authMessage: StateFlow<String?> = _authMessage.asStateFlow()

    private val _pendingSyncConflict = MutableStateFlow(false)
    val pendingSyncConflict: StateFlow<Boolean> = _pendingSyncConflict.asStateFlow()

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
        viewModelScope.launch {
            repository.migrateLegacySessionIfNeeded()
            repository.authSessionFlow.collect { session ->
                if (session != null && !_pendingSyncConflict.value) {
                    repository.syncFromCloud()
                }
            }
        }
    }

    private fun loadCatalogs() {
        viewModelScope.launch {
            _companies.value = repository.getCompanies()
            _jobBoards.value = repository.getJobBoards()
        }
    }

    fun openAuthSheet() {
        _authMessage.value = null
        _showAuthSheet.value = true
    }

    fun dismissAuthSheet() {
        _showAuthSheet.value = false
        _authMessage.value = null
    }

    fun clearAuthMessage() {
        _authMessage.value = null
    }

    fun signIn(email: String, password: String) {
        if (email.isBlank() || password.length < 6) {
            _authMessage.value = "Informe um e-mail valido e senha com pelo menos 6 caracteres."
            return
        }
        viewModelScope.launch {
            _authLoading.value = true
            _authMessage.value = null
            val hadLocalData = repository.hasLocalStoredRecords()
            repository.signIn(email, password).fold(
                onSuccess = {
                    _authLoading.value = false
                    _showAuthSheet.value = false
                    if (hadLocalData) {
                        _pendingSyncConflict.value = true
                    } else {
                        repository.syncFromCloud().fold(
                            onSuccess = { _statusBannerMessage.value = "Conta conectada e dados sincronizados." },
                            onFailure = { err ->
                                _statusBannerMessage.value = err.localizedMessage ?: "Conectado, mas falhou ao sincronizar."
                            }
                        )
                    }
                },
                onFailure = { err ->
                    _authLoading.value = false
                    _authMessage.value = err.localizedMessage ?: "Falha ao entrar na conta."
                }
            )
        }
    }

    fun signUp(email: String, password: String) {
        if (email.isBlank() || password.length < 6) {
            _authMessage.value = "Informe um e-mail valido e senha com pelo menos 6 caracteres."
            return
        }
        viewModelScope.launch {
            _authLoading.value = true
            _authMessage.value = null
            val hadLocalData = repository.hasLocalStoredRecords()
            repository.signUp(email, password).fold(
                onSuccess = { result ->
                    _authLoading.value = false
                    when (result) {
                        is SignUpResult.Authenticated -> {
                            _showAuthSheet.value = false
                            if (hadLocalData) {
                                _pendingSyncConflict.value = true
                            } else {
                                repository.syncFromCloud()
                                _statusBannerMessage.value = "Cadastro concluido e sessao iniciada."
                            }
                        }
                        is SignUpResult.ConfirmationRequired -> {
                            _authMessage.value = "Conta criada. Confirme o e-mail enviado para ${result.email} antes de entrar."
                        }
                    }
                },
                onFailure = { err ->
                    _authLoading.value = false
                    _authMessage.value = err.localizedMessage ?: "Nao foi possivel criar a conta."
                }
            )
        }
    }

    fun sendPasswordReset(email: String) {
        if (email.isBlank()) {
            _authMessage.value = "Informe seu e-mail para recuperar a senha."
            return
        }
        viewModelScope.launch {
            _authLoading.value = true
            _authMessage.value = null
            repository.sendPasswordReset(email).fold(
                onSuccess = {
                    _authLoading.value = false
                    _authMessage.value = "Se o e-mail existir, enviamos o link de recuperacao de senha."
                },
                onFailure = { err ->
                    _authLoading.value = false
                    _authMessage.value = err.localizedMessage ?: "Falha ao enviar recuperacao de senha."
                }
            )
        }
    }

    fun resolveSyncConflict(pushLocal: Boolean?) {
        viewModelScope.launch {
            _pendingSyncConflict.value = false
            when (pushLocal) {
                true -> {
                    repository.pushLocalRecordsToCloudAndSync().fold(
                        onSuccess = { _statusBannerMessage.value = "Dados locais enviados e sincronizados com sua conta." },
                        onFailure = { err -> _statusBannerMessage.value = err.localizedMessage ?: "Falha ao enviar dados locais." }
                    )
                }
                false -> {
                    repository.syncFromCloud().fold(
                        onSuccess = { _statusBannerMessage.value = "Dados da conta carregados com sucesso." },
                        onFailure = { err -> _statusBannerMessage.value = err.localizedMessage ?: "Falha ao carregar dados da conta." }
                    )
                }
                null -> {
                    repository.signOut()
                    _statusBannerMessage.value = "Login cancelado; seus dados locais foram preservados."
                }
            }
        }
    }

    fun signOut() {
        viewModelScope.launch {
            repository.signOut()
            _statusBannerMessage.value = "Sessao encerrada. Voce pode continuar explorando vagas sem conta."
        }
    }

    fun showInfoMessage(message: String) {
        _statusBannerMessage.value = message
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

    private fun handleMutationFailure(err: Throwable) {
        if (err is AuthRequiredException) {
            _showAuthSheet.value = true
        }
        _statusBannerMessage.value = err.localizedMessage ?: "Nao foi possivel salvar a alteracao."
    }

    fun saveProfile(updated: CandidateProfile) {
        viewModelScope.launch {
            repository.saveProfile(updated).fold(
                onSuccess = { _statusBannerMessage.value = "Perfil atualizado e sincronizado." },
                onFailure = { handleMutationFailure(it) }
            )
        }
    }

    fun toggleSavedJob(job: Job) {
        viewModelScope.launch {
            val isSaved = savedJobs.value.any { it.job.id == job.id }
            repository.toggleSavedJob(job, isSaved).fold(
                onSuccess = {
                    _statusBannerMessage.value = if (isSaved) "Vaga removida das salvas." else "Vaga salva na conta."
                },
                onFailure = { handleMutationFailure(it) }
            )
        }
    }

    fun saveCurrentSearch(name: String, enableAlerts: Boolean, frequency: String) {
        viewModelScope.launch {
            repository.saveSearch(
                name = name.ifBlank { _filters.value.query.ifBlank { "Minha busca remota" } },
                filters = _filters.value,
                alertsEnabled = enableAlerts,
                frequency = frequency
            ).fold(
                onSuccess = {
                    _statusBannerMessage.value = if (enableAlerts) {
                        "Busca salva com alertas internos ativados."
                    } else {
                        "Busca salva sem alertas automaticos."
                    }
                },
                onFailure = { handleMutationFailure(it) }
            )
        }
    }

    fun toggleSavedSearchAlert(item: SavedSearchItem, enabled: Boolean, frequency: String) {
        viewModelScope.launch {
            repository.updateSearchAlerts(item, enabled, frequency).onFailure { handleMutationFailure(it) }
        }
    }

    fun deleteSavedSearch(id: Long) {
        viewModelScope.launch {
            repository.deleteSavedSearch(id).onFailure { handleMutationFailure(it) }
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
            repository.upsertApplication(item).fold(
                onSuccess = {
                    _pendingExternalApplyJob.value = null
                    _statusBannerMessage.value = "Candidatura registrada como '${status.labelPt}'."
                },
                onFailure = { handleMutationFailure(it) }
            )
        }
    }

    fun updateApplication(item: JobApplicationItem) {
        viewModelScope.launch {
            repository.upsertApplication(item).fold(
                onSuccess = { _statusBannerMessage.value = "Candidatura atualizada." },
                onFailure = { handleMutationFailure(it) }
            )
        }
    }

    fun deleteApplication(id: Long) {
        viewModelScope.launch {
            repository.deleteApplication(id).fold(
                onSuccess = { _statusBannerMessage.value = "Candidatura removida." },
                onFailure = { handleMutationFailure(it) }
            )
        }
    }

    fun completeOrDismissNextAction(item: JobApplicationItem, completed: Boolean, dismiss: Boolean = false) {
        viewModelScope.launch {
            val updated = if (dismiss) {
                item.copy(nextAction = "", nextActionDone = false)
            } else {
                item.copy(nextActionDone = completed)
            }
            repository.upsertApplication(updated).onFailure { handleMutationFailure(it) }
        }
    }

    fun submitJobFeedback(jobId: String, type: JobFeedbackType) {
        viewModelScope.launch {
            repository.submitJobFeedback(jobId, type).fold(
                onSuccess = {
                    val msg = when (type) {
                        JobFeedbackType.RELEVANT -> "Vaga marcada como relevante para ordenar seus resultados."
                        JobFeedbackType.NOT_INTERESTED -> "Vaga ocultada dos resultados atuais."
                        JobFeedbackType.INCORRECT_DATA -> "Registro de informacao incorreta salvo na conta."
                    }
                    _statusBannerMessage.value = msg
                },
                onFailure = { handleMutationFailure(it) }
            )
        }
    }

    fun markNotificationRead(id: Long) {
        viewModelScope.launch { repository.markNotificationRead(id) }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch { repository.markAllNotificationsRead() }
    }

    suspend fun exportLocalDataJson(): String =
        repository.exportAccountDataJson().getOrElse { err ->
            "{\"error\": \"${err.localizedMessage ?: "Falha ao exportar dados"}\"}"
        }

    fun deleteAllUserData() {
        viewModelScope.launch {
            repository.deleteAllUserData().fold(
                onSuccess = { _statusBannerMessage.value = "Todos os dados da conta e cache local foram apagados." },
                onFailure = { handleMutationFailure(it) }
            )
        }
    }

    fun clearStatusBanner() {
        _statusBannerMessage.value = null
    }
}
