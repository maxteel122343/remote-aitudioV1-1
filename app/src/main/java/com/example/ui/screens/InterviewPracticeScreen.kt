package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.material3.CircularProgressIndicator
import com.example.model.CandidateProfile
import com.example.model.InterviewPracticeMode
import com.example.model.InterviewPracticeSessionItem
import com.example.model.Job
import com.example.ui.components.AiServiceNoticeBanner
import com.example.ui.components.CareerHubCard
import com.example.ui.viewmodel.InterviewPracticeUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterviewPracticeScreen(
    uiState: InterviewPracticeUiState,
    initialJobId: String?,
    availableJobs: List<Job>,
    savedSessions: List<InterviewPracticeSessionItem>,
    profile: CandidateProfile,
    aiNotice: String,
    onGrantAiConsent: (Boolean) -> Unit,
    onBack: () -> Unit,
    onStartPractice: (Job, InterviewPracticeMode) -> Unit,
    onSubmitAnswer: (String) -> Unit,
    onSkipQuestion: () -> Unit,
    onFinishPractice: () -> Unit,
    onSaveSession: () -> Unit,
    onResetPractice: () -> Unit,
    onDeleteSavedSession: (Long) -> Unit
) {
    var pickedJobId by remember(initialJobId, availableJobs) {
        mutableStateOf(initialJobId ?: availableJobs.firstOrNull()?.id)
    }
    var pickedMode by remember { mutableStateOf(InterviewPracticeMode.JOB_QUESTIONS) }
    var answerText by remember { mutableStateOf("") }
    var sessionSavedNotice by remember { mutableStateOf(false) }

    val selectedJob = availableJobs.firstOrNull { it.id == pickedJobId } ?: availableJobs.firstOrNull()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Praticar entrevista") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("interview_practice_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                AiServiceNoticeBanner(text = aiNotice)
            }

            if (uiState.isGenerating) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator()
                        Text("Consultando Workers AI...")
                    }
                }
            }

            uiState.errorMessage?.let { err ->
                item {
                    CareerHubCard(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)) {
                        Text("Falha na pratica com IA", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(4.dp))
                        Text(err, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            if (!profile.aiConsentGranted) {
                item {
                    CareerHubCard {
                        Text("Consentimento explicito necessario", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Antes de enviar suas respostas de entrevista para analise da IA, autorize o uso contextual do seu perfil e respostas.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { onGrantAiConsent(true) }) {
                            Text("Autorizar uso de IA na pratica")
                        }
                    }
                }
            }

            if (!uiState.isActive && !uiState.isFinished) {
                item {
                    CareerHubCard {
                        Text("Simulacao textual contextual", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Esta pratica ajuda voce a estruturar respostas reais (uma pergunta por vez). Nao e uma previsao das perguntas reais da empresa e nao salva sua transcricao por padrao.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))

                        if (availableJobs.isEmpty()) {
                            Text("Carregue ou salve uma vaga para iniciar a pratica vinculada.")
                        } else {
                            Text("Vaga selecionada:", style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.height(6.dp))
                            availableJobs.take(5).forEach { job ->
                                FilterChip(
                                    selected = pickedJobId == job.id,
                                    onClick = { pickedJobId = job.id },
                                    label = { Text("${job.title} (${job.company})") }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Text("Modalidade:", style = MaterialTheme.typography.labelLarge)
                            InterviewPracticeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = pickedMode == mode,
                                    onClick = { pickedMode = mode },
                                    label = { Text(mode.labelPt) }
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    if (selectedJob != null) {
                                        sessionSavedNotice = false
                                        onStartPractice(selectedJob, pickedMode)
                                    }
                                },
                                enabled = selectedJob != null && profile.aiConsentGranted && !uiState.isGenerating,
                                modifier = Modifier.fillMaxWidth().testTag("start_interview_button")
                            ) {
                                Text("Iniciar pratica")
                            }
                        }
                    }
                }

                if (savedSessions.isNotEmpty()) {
                    item { Text("Sessoes salvas por voce", style = MaterialTheme.typography.titleMedium) }
                    items(savedSessions, key = { it.id }) { sess ->
                        CareerHubCard {
                            Text("${sess.jobTitle} (${sess.company})", style = MaterialTheme.typography.titleMedium)
                            Text(sess.summary, style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { onDeleteSavedSession(sess.id) }) {
                                Text("Excluir sessao")
                            }
                        }
                    }
                }
            } else if (uiState.isActive) {
                item {
                    CareerHubCard {
                        Text(
                            "Pergunta ${uiState.turns.size + 1} • ${uiState.selectedJob?.title.orEmpty()}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(uiState.currentQuestion, style = MaterialTheme.typography.titleMedium)
                    }
                }

                uiState.lastFeedback?.let { fb ->
                    item {
                        CareerHubCard(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)) {
                            Text("Feedback sobre sua resposta anterior", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text("• Clareza: ${fb.clarityNote}", style = MaterialTheme.typography.bodyMedium)
                            Text("• Especificidade: ${fb.specificityNote}", style = MaterialTheme.typography.bodyMedium)
                            Text("• Requisitos: ${fb.requirementAlignmentNote}", style = MaterialTheme.typography.bodyMedium)
                            Text("• Estrutura STAR: ${fb.starTip}", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = answerText,
                        onValueChange = { answerText = it },
                        label = { Text("Sua resposta (baseada em experiencias reais)") },
                        modifier = Modifier.fillMaxWidth().testTag("interview_answer_input"),
                        minLines = 4
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                val a = answerText
                                answerText = ""
                                onSubmitAnswer(a)
                            },
                            enabled = answerText.isNotBlank() && !uiState.isGenerating,
                            modifier = Modifier.weight(1f).testTag("interview_submit_answer")
                        ) {
                            Text("Enviar resposta")
                        }
                        OutlinedButton(
                            onClick = onSkipQuestion,
                            enabled = !uiState.isGenerating
                        ) {
                            Text("Pular pergunta")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onFinishPractice, modifier = Modifier.fillMaxWidth()) {
                        Text("Encerrar pratica")
                    }
                }
            } else {
                item {
                    CareerHubCard {
                        Text("Resumo da sessao", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(8.dp))
                        Text(uiState.finalSummary, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Por privacidade, a transcricao nao e salva automaticamente.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!sessionSavedNotice) {
                                Button(onClick = {
                                    onSaveSession()
                                    sessionSavedNotice = true
                                }) {
                                    Text("Salvar sessao")
                                }
                            } else {
                                Text("Sessao salva.", color = MaterialTheme.colorScheme.primary)
                            }
                            Spacer(Modifier.width(4.dp))
                            OutlinedButton(onClick = onResetPractice) {
                                Text("Nova pratica")
                            }
                        }
                    }
                }
            }
        }
    }
}
