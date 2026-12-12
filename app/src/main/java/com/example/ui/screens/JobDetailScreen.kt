package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.repository.MatchingEngine
import com.example.model.ApplicationStatus
import com.example.model.CandidateProfile
import com.example.model.Job
import com.example.model.JobFeedbackType
import com.example.ui.components.CareerHubCard
import com.example.ui.components.EligibilityBadge
import com.example.ui.components.ExternalSiteConfirmDialog
import com.example.ui.components.FreshnessBadge
import com.example.ui.components.formatDateShortPt
import com.example.ui.components.openExternalBrowser

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun JobDetailScreen(
    job: Job?,
    profile: CandidateProfile,
    isSaved: Boolean,
    onBack: () -> Unit,
    onToggleSave: (Job) -> Unit,
    onOpenCompany: (String, String) -> Unit,
    onExternalApplyOpened: (Job) -> Unit,
    onRegisterApplication: (Job, ApplicationStatus) -> Unit,
    onPrepareResume: (String) -> Unit,
    onSubmitFeedback: (String, JobFeedbackType) -> Unit
) {
    val context = LocalContext.current
    var showExternalConfirm by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Detalhe da vaga") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("job_detail_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                },
                actions = {
                    if (job != null) {
                        IconButton(onClick = { onToggleSave(job) }, modifier = Modifier.testTag("job_detail_save")) {
                            Icon(
                                imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = if (isSaved) "Remover vaga salva" else "Salvar vaga"
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (job == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Vaga nao encontrada ou removida da fonte.", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onBack) { Text("Voltar") }
            }
            return@Scaffold
        }

        val evaluation = remember(job, profile) { MatchingEngine.evaluateJob(job, profile) }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("job_detail_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                CareerHubCard {
                    Text(job.title, style = MaterialTheme.typography.headlineMedium)
                    Spacer(Modifier.height(4.dp))
                    TextButton(
                        onClick = { onOpenCompany(job.companySlug.orEmpty(), job.company) },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(Icons.Filled.Business, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(job.company, style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FreshnessBadge(job.freshnessStatus)
                        EligibilityBadge(evaluation.eligibilityStatus)
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Modalidade: ${job.workMode} • Contrato: ${job.contractType}", style = MaterialTheme.typography.bodyMedium)
                    Text("Senioridade: ${job.seniority}", style = MaterialTheme.typography.bodyMedium)
                    Text("Localizacao aceita: ${job.eligibilityDisplay}", style = MaterialTheme.typography.bodyMedium)
                    Text("Idioma: ${job.languageRequirement} • Fuso: ${job.timezoneRequirement}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Salario: ${job.salaryDisplay} (Fonte: ${job.salarySource})",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            item {
                CareerHubCard {
                    Text("Compatibilidade com seu perfil", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    evaluation.matchReasons.forEach { reason ->
                        Text("• $reason", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    }
                    if (evaluation.knownGaps.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text("Lacunas ou dados ausentes:", style = MaterialTheme.typography.labelLarge)
                        evaluation.knownGaps.forEach { gap ->
                            Text("• $gap", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            item {
                CareerHubCard {
                    Text("Resumo e requisitos identificados da fonte", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(job.descriptionSummary, style = MaterialTheme.typography.bodyMedium)
                    if (job.requirements.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Requisitos destacados:", style = MaterialTheme.typography.labelLarge)
                        job.requirements.forEach { req ->
                            Text("• $req", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (job.skills.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            job.skills.forEach { s ->
                                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.extraSmall) {
                                    Text(s, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }

            item {
                CareerHubCard {
                    Text("Origem e verificacao", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text("Fonte original: ${job.sourceName}", style = MaterialTheme.typography.bodyMedium)
                    if (job.additionalSources.isNotEmpty()) {
                        Text("Tambem encontrada em: ${job.additionalSources.joinToString(", ")}", style = MaterialTheme.typography.bodyMedium)
                    }
                    Text("Publicacao: ${formatDateShortPt(job.publishedAtMillis)}", style = MaterialTheme.typography.bodyMedium)
                    Text("Ultima verificacao: ${formatDateShortPt(job.verifiedAtMillis)}", style = MaterialTheme.typography.bodyMedium)
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { showExternalConfirm = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("apply_external_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Candidatar-se no site oficial")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onRegisterApplication(job, ApplicationStatus.ENVIADA) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("register_application_button")
                        ) {
                            Text("Registrar candidatura")
                        }
                        OutlinedButton(
                            onClick = { onPrepareResume(job.id) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("prepare_resume_button")
                        ) {
                            Icon(Icons.Filled.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Preparar curriculo")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(onClick = { onSubmitFeedback(job.id, JobFeedbackType.RELEVANT) }) {
                            Icon(Icons.Filled.ThumbUp, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Relevante")
                        }
                        TextButton(onClick = { onSubmitFeedback(job.id, JobFeedbackType.NOT_INTERESTED) }) {
                            Icon(Icons.Filled.ThumbDown, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Nao interessa")
                        }
                        TextButton(onClick = { onSubmitFeedback(job.id, JobFeedbackType.INCORRECT_DATA) }) {
                            Icon(Icons.Filled.Flag, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Reportar erro")
                        }
                    }
                }
            }
        }
    }

    if (showExternalConfirm && job != null) {
        ExternalSiteConfirmDialog(
            siteLabel = job.company,
            url = job.applyUrl,
            onConfirm = {
                showExternalConfirm = false
                onExternalApplyOpened(job)
                openExternalBrowser(context, job.applyUrl)
            },
            onDismiss = { showExternalConfirm = false }
        )
    }
}
