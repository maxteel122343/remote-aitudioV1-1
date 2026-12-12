package com.example.ui.navigation

import kotlinx.serialization.Serializable

// 5 Primary Sections (Section 5 of ESPECIFICACAO_V1_CAREERHUB.md)
@Serializable object HojeRoute
@Serializable object BuscarRoute
@Serializable object CandidaturasRoute
@Serializable object AssistenteRoute
@Serializable object PerfilRoute

// Secondary Routes
@Serializable data class JobDetailRoute(val jobId: String)
@Serializable data class CompanyDetailRoute(val slug: String, val fallbackName: String)
@Serializable data class InterviewPracticeRoute(val jobId: String? = null)
@Serializable object ResumeHubRoute
@Serializable data class ResumeReviewRoute(val documentId: Long)
@Serializable data class ResumeEditorRoute(val versionId: Long? = null, val targetJobId: String? = null)
@Serializable data class ApplicationReflectionRoute(val applicationId: Long)
@Serializable object NotificationsRoute
@Serializable object OnboardingRoute
