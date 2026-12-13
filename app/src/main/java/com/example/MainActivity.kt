package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.data.ai.WorkersAiRepository
import com.example.data.local.CareerHubDatabase
import com.example.data.network.AssetsCatalogRepository
import com.example.data.network.LiveJobsService
import com.example.data.repository.CareerHubRepository
import com.example.data.resume.ResumeFileManager
import com.example.data.supabase.SupabaseClient
import com.example.model.ApplicationStatus
import com.example.model.ResumeVersionItem
import com.example.model.SearchFilters
import com.example.model.UiState
import com.example.ui.components.AuthModalDialog
import com.example.ui.components.ReturnFromExternalApplyDialog
import com.example.ui.components.SyncConflictDialog
import com.example.ui.navigation.ApplicationReflectionRoute
import com.example.ui.navigation.AssistenteRoute
import com.example.ui.navigation.BuscarRoute
import com.example.ui.navigation.CandidaturasRoute
import com.example.ui.navigation.CompanyDetailRoute
import com.example.ui.navigation.HojeRoute
import com.example.ui.navigation.InterviewPracticeRoute
import com.example.ui.navigation.JobDetailRoute
import com.example.ui.navigation.NotificationsRoute
import com.example.ui.navigation.OnboardingRoute
import com.example.ui.navigation.PerfilRoute
import com.example.ui.navigation.ResumeEditorRoute
import com.example.ui.navigation.ResumeHubRoute
import com.example.ui.navigation.ResumeReviewRoute
import com.example.ui.screens.ApplicationReflectionScreen
import com.example.ui.screens.AssistenteScreen
import com.example.ui.screens.BuscarScreen
import com.example.ui.screens.CandidaturasScreen
import com.example.ui.screens.CompanyDetailScreen
import com.example.ui.screens.HojeScreen
import com.example.ui.screens.InterviewPracticeScreen
import com.example.ui.screens.JobDetailScreen
import com.example.ui.screens.NotificationsScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PerfilScreen
import com.example.ui.screens.ResumeEditorScreen
import com.example.ui.screens.ResumeHubScreen
import com.example.ui.screens.ResumeReviewScreen
import com.example.ui.theme.CareerHubTheme
import com.example.ui.viewmodel.AssistantViewModel
import com.example.ui.viewmodel.CareerHubViewModel

private data class TopLevelNavItem(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
    val matches: (androidx.navigation.NavDestination?) -> Boolean
)

class MainActivity : ComponentActivity() {

    private val supabaseClient by lazy { SupabaseClient(applicationContext) }

    private val appRepository by lazy {
        val db = CareerHubDatabase.getInstance(applicationContext)
        CareerHubRepository(
            dao = db.careerHubDao(),
            assetsCatalog = AssetsCatalogRepository(applicationContext),
            liveJobsService = LiveJobsService(),
            supabaseClient = supabaseClient
        )
    }

    private val aiRepository by lazy {
        WorkersAiRepository(accessTokenProvider = { supabaseClient.currentAccessToken() })
    }
    private val resumeFileManager by lazy { ResumeFileManager(applicationContext) }

    private val careerViewModel: CareerHubViewModel by viewModels {
        viewModelFactory {
            initializer { CareerHubViewModel(appRepository) }
        }
    }

    private val assistantViewModel: AssistantViewModel by viewModels {
        viewModelFactory {
            initializer { AssistantViewModel(appRepository, aiRepository, resumeFileManager) }
        }
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val windowSizeClass = calculateWindowSizeClass(this)
            CareerHubTheme {
                CareerHubRoot(
                    useNavRail = windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact,
                    careerViewModel = careerViewModel,
                    assistantViewModel = assistantViewModel
                )
            }
        }
    }
}

@Composable
private fun CareerHubRoot(
    useNavRail: Boolean,
    careerViewModel: CareerHubViewModel,
    assistantViewModel: AssistantViewModel
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val snackbarHostState = remember { SnackbarHostState() }

    val authSession by careerViewModel.authSession.collectAsStateWithLifecycle()
    val showAuthSheet by careerViewModel.showAuthSheet.collectAsStateWithLifecycle()
    val authLoading by careerViewModel.authLoading.collectAsStateWithLifecycle()
    val authMessage by careerViewModel.authMessage.collectAsStateWithLifecycle()
    val pendingSyncConflict by careerViewModel.pendingSyncConflict.collectAsStateWithLifecycle()

    val profile by careerViewModel.profile.collectAsStateWithLifecycle()
    val liveJobsState by careerViewModel.liveJobsState.collectAsStateWithLifecycle()
    val searchResults by careerViewModel.searchResults.collectAsStateWithLifecycle()
    val recommendations by careerViewModel.topRecommendations.collectAsStateWithLifecycle()
    val filters by careerViewModel.filters.collectAsStateWithLifecycle()
    val savedJobs by careerViewModel.savedJobs.collectAsStateWithLifecycle()
    val savedSearches by careerViewModel.savedSearches.collectAsStateWithLifecycle()
    val applications by careerViewModel.applications.collectAsStateWithLifecycle()
    val notifications by careerViewModel.notifications.collectAsStateWithLifecycle()
    val companies by careerViewModel.companies.collectAsStateWithLifecycle()
    val jobBoards by careerViewModel.jobBoards.collectAsStateWithLifecycle()
    val pendingExternalJob by careerViewModel.pendingExternalApplyJob.collectAsStateWithLifecycle()
    val statusBannerMessage by careerViewModel.statusBannerMessage.collectAsStateWithLifecycle()

    val chatMessages by assistantViewModel.messages.collectAsStateWithLifecycle()
    val isChatLoading by assistantViewModel.isChatLoading.collectAsStateWithLifecycle()
    val interviewState by assistantViewModel.interviewState.collectAsStateWithLifecycle()
    val savedInterviewSessions by assistantViewModel.savedInterviewSessions.collectAsStateWithLifecycle()
    val resumeDocuments by assistantViewModel.resumeDocuments.collectAsStateWithLifecycle()
    val resumeVersions by assistantViewModel.resumeVersions.collectAsStateWithLifecycle()
    val uploadState by assistantViewModel.uploadState.collectAsStateWithLifecycle()
    val uploadMessage by assistantViewModel.uploadMessage.collectAsStateWithLifecycle()
    val lastImportedDocId by assistantViewModel.lastImportedDocId.collectAsStateWithLifecycle()
    val resumeSuggestions by assistantViewModel.resumeSuggestions.collectAsStateWithLifecycle()
    val isSuggestionsLoading by assistantViewModel.isSuggestionsLoading.collectAsStateWithLifecycle()
    val suggestionsError by assistantViewModel.suggestionsError.collectAsStateWithLifecycle()
    val reflectionResult by assistantViewModel.reflectionResult.collectAsStateWithLifecycle()
    val isReflectionLoading by assistantViewModel.isReflectionLoading.collectAsStateWithLifecycle()
    val reflectionError by assistantViewModel.reflectionError.collectAsStateWithLifecycle()
    val authRequiredEvent by assistantViewModel.authRequiredEvent.collectAsStateWithLifecycle()
    val actionErrorMessage by assistantViewModel.actionErrorMessage.collectAsStateWithLifecycle()

    val availableJobs = (liveJobsState as? UiState.Success)?.data ?: emptyList()

    LaunchedEffect(statusBannerMessage) {
        statusBannerMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            careerViewModel.clearStatusBanner()
        }
    }

    LaunchedEffect(authRequiredEvent) {
        if (authRequiredEvent) {
            careerViewModel.openAuthSheet()
            assistantViewModel.consumeAuthRequiredEvent()
        }
    }

    LaunchedEffect(actionErrorMessage) {
        actionErrorMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            assistantViewModel.clearActionError()
        }
    }

    val topLevelItems = remember {
        listOf(
            TopLevelNavItem(
                route = HojeRoute,
                label = "Hoje",
                selectedIcon = Icons.Filled.Home,
                unselectedIcon = Icons.Outlined.Home,
                testTag = "nav_hoje",
                matches = { it?.hasRoute<HojeRoute>() == true }
            ),
            TopLevelNavItem(
                route = BuscarRoute,
                label = "Buscar",
                selectedIcon = Icons.Filled.Search,
                unselectedIcon = Icons.Outlined.Search,
                testTag = "nav_buscar",
                matches = { it?.hasRoute<BuscarRoute>() == true }
            ),
            TopLevelNavItem(
                route = CandidaturasRoute,
                label = "Candidaturas",
                selectedIcon = Icons.Filled.Work,
                unselectedIcon = Icons.Outlined.WorkOutline,
                testTag = "nav_candidaturas",
                matches = { it?.hasRoute<CandidaturasRoute>() == true }
            ),
            TopLevelNavItem(
                route = AssistenteRoute,
                label = "Assistente",
                selectedIcon = Icons.Filled.AutoAwesome,
                unselectedIcon = Icons.Outlined.AutoAwesome,
                testTag = "nav_assistente",
                matches = { it?.hasRoute<AssistenteRoute>() == true }
            ),
            TopLevelNavItem(
                route = PerfilRoute,
                label = "Perfil",
                selectedIcon = Icons.Filled.Person,
                unselectedIcon = Icons.Outlined.Person,
                testTag = "nav_perfil",
                matches = { it?.hasRoute<PerfilRoute>() == true }
            )
        )
    }

    val isTopLevelDestination = topLevelItems.any { it.matches(currentDestination) }

    fun navigateTopLevel(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        contentWindowInsets = if (isTopLevelDestination) ScaffoldDefaults.contentWindowInsets else WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (isTopLevelDestination && !useNavRail) {
                NavigationBar {
                    topLevelItems.forEach { item ->
                        val selected = item.matches(currentDestination)
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navigateTopLevel(item.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label
                                )
                            },
                            label = { Text(item.label, maxLines = 1) },
                            modifier = Modifier.testTag(item.testTag)
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isTopLevelDestination && useNavRail) {
                NavigationRail {
                    topLevelItems.forEach { item ->
                        val selected = item.matches(currentDestination)
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopLevel(item.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                    contentDescription = item.label
                                )
                            },
                            label = { Text(item.label) },
                            modifier = Modifier.testTag(item.testTag)
                        )
                    }
                }
            }

            NavHost(
                navController = navController,
                startDestination = HojeRoute,
                modifier = Modifier.weight(1f)
            ) {
                composable<HojeRoute> {
                    HojeScreen(
                        profile = profile,
                        liveJobsState = liveJobsState,
                        recommendations = recommendations,
                        savedJobs = savedJobs,
                        applications = applications,
                        notifications = notifications,
                        onQuickSearch = { q ->
                            careerViewModel.updateFilters { it.copy(query = q.trim()) }
                            navigateTopLevel(BuscarRoute)
                        },
                        onOpenOnboarding = { navController.navigate(OnboardingRoute) },
                        onOpenProfile = { navigateTopLevel(PerfilRoute) },
                        onOpenNotifications = { navController.navigate(NotificationsRoute) },
                        onOpenJobDetail = { jobId -> navController.navigate(JobDetailRoute(jobId)) },
                        onToggleSaveJob = { job -> careerViewModel.toggleSavedJob(job) },
                        onOpenCandidaturas = { navigateTopLevel(CandidaturasRoute) },
                        onCompleteNextAction = { app, done -> careerViewModel.completeOrDismissNextAction(app, done) },
                        onDismissNextAction = { app -> careerViewModel.completeOrDismissNextAction(app, completed = false, dismiss = true) },
                        onRetryFetch = { careerViewModel.refreshLiveJobs() }
                    )
                }

                composable<BuscarRoute> {
                    BuscarScreen(
                        filters = filters,
                        profile = profile,
                        liveJobsState = liveJobsState,
                        searchResults = searchResults,
                        savedJobs = savedJobs,
                        savedSearches = savedSearches,
                        companies = companies,
                        jobBoards = jobBoards,
                        onUpdateFilters = { transform -> careerViewModel.updateFilters(transform) },
                        onClearFilters = { careerViewModel.clearFilters() },
                        onRetryFetch = { careerViewModel.refreshLiveJobs() },
                        onOpenJobDetail = { jobId -> navController.navigate(JobDetailRoute(jobId)) },
                        onToggleSaveJob = { job -> careerViewModel.toggleSavedJob(job) },
                        onSaveSearch = { name, alerts, freq -> careerViewModel.saveCurrentSearch(name, alerts, freq) },
                        onToggleSearchAlert = { item, enabled, freq -> careerViewModel.toggleSavedSearchAlert(item, enabled, freq) },
                        onDeleteSavedSearch = { id -> careerViewModel.deleteSavedSearch(id) },
                        onOpenCompanyDetail = { slug, name ->
                            navController.navigate(CompanyDetailRoute(slug = slug, fallbackName = name))
                        }
                    )
                }

                composable<CandidaturasRoute> {
                    CandidaturasScreen(
                        applications = applications,
                        onUpdateApplication = { item -> careerViewModel.updateApplication(item) },
                        onDeleteApplication = { id -> careerViewModel.deleteApplication(id) },
                        onOpenInterviewPractice = { jobId ->
                            navController.navigate(InterviewPracticeRoute(jobId = jobId))
                        },
                        onOpenReflection = { appId ->
                            navController.navigate(ApplicationReflectionRoute(applicationId = appId))
                        },
                        onExploreJobs = { navigateTopLevel(BuscarRoute) }
                    )
                }

                composable<AssistenteRoute> {
                    AssistenteScreen(
                        messages = chatMessages,
                        isLoading = isChatLoading,
                        aiNotice = assistantViewModel.aiStatusNotice,
                        profile = profile,
                        availableJobs = availableJobs,
                        onGrantAiConsent = { granted ->
                            careerViewModel.saveProfile(profile.copy(aiConsentGranted = granted))
                        },
                        onSendMessage = { text, focused ->
                            assistantViewModel.sendChatMessage(text, profile, focused, availableJobs)
                        },
                        onNewConversation = { assistantViewModel.clearChatHistory() },
                        onApplyProposedFilters = { proposed ->
                            careerViewModel.applyFilterPreset(proposed)
                            navigateTopLevel(BuscarRoute)
                        },
                        onOpenJobDetail = { jobId -> navController.navigate(JobDetailRoute(jobId)) },
                        onOpenInterviewPractice = { navController.navigate(InterviewPracticeRoute()) },
                        onOpenResumeHub = { navController.navigate(ResumeHubRoute) }
                    )
                }

                composable<PerfilRoute> {
                    PerfilScreen(
                        profile = profile,
                        authSession = authSession,
                        isSupabaseConfigured = careerViewModel.isSupabaseConfigured,
                        onOpenAuth = { careerViewModel.openAuthSheet() },
                        onSignOut = {
                            assistantViewModel.clearChatHistory()
                            assistantViewModel.resetInterviewPractice()
                            careerViewModel.signOut()
                        },
                        onSaveProfile = { updated -> careerViewModel.saveProfile(updated) },
                        onOpenOnboarding = { navController.navigate(OnboardingRoute) },
                        onOpenResumeHub = { navController.navigate(ResumeHubRoute) },
                        onClearAiHistory = { assistantViewModel.clearChatHistory() },
                        onExportJson = { careerViewModel.exportLocalDataJson() },
                        onDeleteAllData = {
                            assistantViewModel.clearChatHistory()
                            assistantViewModel.resetInterviewPractice()
                            careerViewModel.deleteAllUserData()
                        }
                    )
                }

                composable<JobDetailRoute> { entry ->
                    val route = entry.toRoute<JobDetailRoute>()
                    val job = careerViewModel.findJobById(route.jobId)
                    val isSaved = savedJobs.any { it.job.id == route.jobId }
                    JobDetailScreen(
                        job = job,
                        profile = profile,
                        isSaved = isSaved,
                        onBack = { navController.popBackStack() },
                        onToggleSave = { careerViewModel.toggleSavedJob(it) },
                        onOpenCompany = { slug, name ->
                            navController.navigate(CompanyDetailRoute(slug = slug, fallbackName = name))
                        },
                        onExternalApplyOpened = { careerViewModel.markExternalApplyOpened(it) },
                        onRegisterApplication = { item, status ->
                            careerViewModel.registerApplicationFromJob(item, status)
                        },
                        onPrepareResume = { jId ->
                            navController.navigate(ResumeEditorRoute(versionId = null, targetJobId = jId))
                        },
                        onSubmitFeedback = { jId, type ->
                            careerViewModel.submitJobFeedback(jId, type)
                        }
                    )
                }

                composable<CompanyDetailRoute> { entry ->
                    val route = entry.toRoute<CompanyDetailRoute>()
                    val company = careerViewModel.findCompany(route.slug, route.fallbackName)
                    val relatedJobs = availableJobs.filter { j ->
                        (route.slug.isNotBlank() && j.companySlug.equals(route.slug, ignoreCase = true)) ||
                            j.company.equals(route.fallbackName, ignoreCase = true)
                    }
                    CompanyDetailScreen(
                        company = company,
                        fallbackName = route.fallbackName,
                        relatedJobs = relatedJobs,
                        profile = profile,
                        savedJobIds = savedJobs.map { it.job.id }.toSet(),
                        onBack = { navController.popBackStack() },
                        onOpenJobDetail = { jobId -> navController.navigate(JobDetailRoute(jobId)) },
                        onToggleSaveJob = { careerViewModel.toggleSavedJob(it) }
                    )
                }

                composable<InterviewPracticeRoute> { entry ->
                    val route = entry.toRoute<InterviewPracticeRoute>()
                    InterviewPracticeScreen(
                        uiState = interviewState,
                        initialJobId = route.jobId,
                        availableJobs = availableJobs,
                        savedSessions = savedInterviewSessions,
                        profile = profile,
                        aiNotice = assistantViewModel.aiStatusNotice,
                        onGrantAiConsent = { granted ->
                            careerViewModel.saveProfile(profile.copy(aiConsentGranted = granted))
                        },
                        onBack = { navController.popBackStack() },
                        onStartPractice = { job, mode ->
                            assistantViewModel.startInterviewPractice(job, profile, mode)
                        },
                        onSubmitAnswer = { ans -> assistantViewModel.submitInterviewAnswer(ans, profile) },
                        onSkipQuestion = { assistantViewModel.skipInterviewQuestion(profile) },
                        onFinishPractice = { assistantViewModel.finishInterviewPractice(profile.aiConsentGranted) },
                        onSaveSession = { assistantViewModel.saveCompletedInterviewSession() },
                        onResetPractice = { assistantViewModel.resetInterviewPractice() },
                        onDeleteSavedSession = { id -> assistantViewModel.deleteInterviewSession(id) }
                    )
                }

                composable<ResumeHubRoute> {
                    ResumeHubScreen(
                        documents = resumeDocuments,
                        versions = resumeVersions,
                        uploadState = uploadState,
                        uploadMessage = uploadMessage,
                        lastImportedDocId = lastImportedDocId,
                        onBack = { navController.popBackStack() },
                        onImportUri = { uri -> assistantViewModel.importResumeUri(uri, profile.aiConsentGranted) },
                        onOpenReview = { docId -> navController.navigate(ResumeReviewRoute(docId)) },
                        onCreateFromProfile = {
                            navController.navigate(ResumeEditorRoute(versionId = null, targetJobId = null))
                        },
                        onOpenEditor = { verId ->
                            navController.navigate(ResumeEditorRoute(versionId = verId, targetJobId = null))
                        },
                        onOpenSignedOriginal = { path -> assistantViewModel.getSignedResumeUrl(path) },
                        onDeleteDocument = { doc -> assistantViewModel.deleteResumeDocument(doc) },
                        onDeleteVersion = { id -> assistantViewModel.deleteResumeVersion(id) },
                        onClearUploadStatus = { assistantViewModel.clearUploadStatus() }
                    )
                }

                composable<ResumeReviewRoute> { entry ->
                    val route = entry.toRoute<ResumeReviewRoute>()
                    val doc = resumeDocuments.firstOrNull { it.id == route.documentId }
                    ResumeReviewScreen(
                        document = doc,
                        onBack = { navController.popBackStack() },
                        onConfirmToVersion = { editedText, lang ->
                            val sections = assistantViewModel.parseToSections(
                                rawText = editedText,
                                fallbackName = doc?.fileName?.substringBeforeLast('.') ?: "Candidato(a)"
                            )
                            val newVersion = ResumeVersionItem(
                                sourceDocumentId = doc?.id,
                                title = doc?.fileName?.substringBeforeLast('.')?.ifBlank { "Curriculo importado" }
                                    ?: "Curriculo importado",
                                language = lang,
                                sections = sections,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                            assistantViewModel.createResumeVersionAndThen(newVersion) { newId ->
                                navController.navigate(ResumeEditorRoute(versionId = newId)) {
                                    popUpTo<ResumeReviewRoute> { inclusive = true }
                                }
                            }
                        }
                    )
                }

                composable<ResumeEditorRoute> { entry ->
                    val route = entry.toRoute<ResumeEditorRoute>()
                    val existing = route.versionId?.let { vid -> resumeVersions.firstOrNull { it.id == vid } }
                    val targetJob = (route.targetJobId ?: existing?.targetJobId)?.let { jId ->
                        careerViewModel.findJobById(jId)
                    }
                    LaunchedEffect(route.versionId, route.targetJobId) {
                        assistantViewModel.clearResumeSuggestions()
                    }
                    ResumeEditorScreen(
                        existingVersion = existing,
                        targetJob = targetJob,
                        profile = profile,
                        suggestions = resumeSuggestions,
                        isSuggestionsLoading = isSuggestionsLoading,
                        suggestionsError = suggestionsError,
                        aiNotice = assistantViewModel.aiStatusNotice,
                        onGrantAiConsent = { granted ->
                            careerViewModel.saveProfile(profile.copy(aiConsentGranted = granted))
                        },
                        onBack = { navController.popBackStack() },
                        onRequestSuggestions = { sec, job, lang ->
                            assistantViewModel.requestResumeSuggestions(sec, job, profile, lang)
                        },
                        onClearSuggestions = { assistantViewModel.clearResumeSuggestions() },
                        onSaveVersion = { version -> assistantViewModel.saveResumeVersion(version) },
                        onExportPdfUri = { uri, sec -> assistantViewModel.exportPdfToUri(uri, sec) },
                        onExportDocxUri = { uri, sec -> assistantViewModel.exportDocxToUri(uri, sec) },
                        onSharePdfFile = { name, sec -> assistantViewModel.exportPdfToCacheFile(name, sec) },
                        onShareDocxFile = { name, sec -> assistantViewModel.exportDocxToCacheFile(name, sec) }
                    )
                }

                composable<ApplicationReflectionRoute> { entry ->
                    val route = entry.toRoute<ApplicationReflectionRoute>()
                    val app = applications.firstOrNull { it.id == route.applicationId }
                    LaunchedEffect(route.applicationId) {
                        assistantViewModel.clearReflection()
                    }
                    ApplicationReflectionScreen(
                        application = app,
                        reflection = reflectionResult,
                        isLoading = isReflectionLoading,
                        errorMessage = reflectionError,
                        aiConsentGranted = profile.aiConsentGranted,
                        aiNotice = assistantViewModel.aiStatusNotice,
                        onGrantAiConsent = { granted ->
                            careerViewModel.saveProfile(profile.copy(aiConsentGranted = granted))
                        },
                        onBack = { navController.popBackStack() },
                        onSaveFeedbackAndGenerate = { updatedApp ->
                            careerViewModel.updateApplication(updatedApp)
                            assistantViewModel.generateApplicationReflection(
                                application = updatedApp,
                                job = careerViewModel.findJobById(updatedApp.jobId),
                                profile = profile
                            )
                        },
                        onSaveNextAction = { updatedApp, actionText ->
                            careerViewModel.updateApplication(
                                updatedApp.copy(nextAction = actionText, nextActionDone = false)
                            )
                        }
                    )
                }

                composable<NotificationsRoute> {
                    NotificationsScreen(
                        notifications = notifications,
                        onBack = { navController.popBackStack() },
                        onMarkRead = { id -> careerViewModel.markNotificationRead(id) },
                        onMarkAllRead = { careerViewModel.markAllNotificationsRead() }
                    )
                }

                composable<OnboardingRoute> {
                    OnboardingScreen(
                        initialProfile = profile,
                        onBack = { navController.popBackStack() },
                        onConfirmAndGenerateSearch = { updatedProfile ->
                            careerViewModel.applyFilterPreset(
                                SearchFilters(
                                    query = updatedProfile.targetRole,
                                    eligibleCountry = updatedProfile.residenceCountry,
                                    workMode = updatedProfile.workModes.firstOrNull().orEmpty(),
                                    contractType = updatedProfile.contractTypes.firstOrNull().orEmpty(),
                                    seniority = if (updatedProfile.seniority == "A definir") "" else updatedProfile.seniority,
                                    technology = updatedProfile.skills.firstOrNull().orEmpty(),
                                    language = updatedProfile.languages.firstOrNull().orEmpty(),
                                    timezone = updatedProfile.timezonePreference
                                )
                            )
                            careerViewModel.saveProfile(updatedProfile)
                            navController.navigate(BuscarRoute) {
                                popUpTo<OnboardingRoute> { inclusive = true }
                            }
                        }
                    )
                }
            }
        }
    }

    pendingExternalJob?.let { job ->
        ReturnFromExternalApplyDialog(
            job = job,
            onRegisterSent = {
                careerViewModel.registerApplicationFromJob(job, ApplicationStatus.ENVIADA)
            },
            onSaveOnly = {
                careerViewModel.registerApplicationFromJob(job, ApplicationStatus.SALVA)
            },
            onDismiss = {
                careerViewModel.dismissExternalApplyPrompt()
            }
        )
    }

    if (showAuthSheet) {
        AuthModalDialog(
            isSupabaseConfigured = careerViewModel.isSupabaseConfigured,
            isLoading = authLoading,
            statusMessage = authMessage,
            onSignIn = { email, pwd -> careerViewModel.signIn(email, pwd) },
            onSignUp = { email, pwd -> careerViewModel.signUp(email, pwd) },
            onResetPassword = { email -> careerViewModel.sendPasswordReset(email) },
            onDismiss = { careerViewModel.dismissAuthSheet() }
        )
    }

    if (pendingSyncConflict) {
        SyncConflictDialog(
            onPushLocalToCloud = { careerViewModel.resolveSyncConflict(true) },
            onUseCloudOnly = { careerViewModel.resolveSyncConflict(false) },
            onCancelAndPreserveLocal = { careerViewModel.resolveSyncConflict(null) }
        )
    }
}
