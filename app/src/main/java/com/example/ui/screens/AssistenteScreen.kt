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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AddComment
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FilterAlt
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.ai.AiChatMessage
import com.example.model.CandidateProfile
import com.example.model.Job
import com.example.model.SearchFilters
import com.example.ui.components.AiServiceNoticeBanner
import com.example.ui.components.CareerHubCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistenteScreen(
    messages: List<AiChatMessage>,
    isLoading: Boolean,
    aiNotice: String,
    profile: CandidateProfile,
    availableJobs: List<Job>,
    onGrantAiConsent: (Boolean) -> Unit,
    onSendMessage: (String, Job?) -> Unit,
    onNewConversation: () -> Unit,
    onApplyProposedFilters: (SearchFilters) -> Unit,
    onOpenJobDetail: (String) -> Unit,
    onOpenInterviewPractice: () -> Unit,
    onOpenResumeHub: () -> Unit
) {
    var inputText by remember { mutableStateOf("") }
    var selectedJobId by remember { mutableStateOf(availableJobs.firstOrNull()?.id) }
    val focusedJob = remember(selectedJobId, availableJobs) {
        availableJobs.firstOrNull { it.id == selectedJobId }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("assistente_screen")
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Assistente de carreira", style = MaterialTheme.typography.headlineMedium)
                TextButton(onClick = onNewConversation, modifier = Modifier.testTag("assistant_new_chat")) {
                    Icon(Icons.Filled.AddComment, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Nova conversa")
                }
            }
            Spacer(Modifier.height(6.dp))
            AiServiceNoticeBanner(text = aiNotice)
        }

        if (!profile.aiConsentGranted) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CareerHubCard {
                    Text("Consentimento para uso contextual", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Antes de usar o Assistente, confirme se deseja compartilhar seu perfil confirmado e os dados das vagas selecionadas para gerar sugestoes revisaveis. Nenhuma alteracao e salva sem sua confirmacao.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = false, onCheckedChange = { onGrantAiConsent(it) })
                        Text("Autorizo o processamento contextual dos dados confirmados")
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { onGrantAiConsent(true) },
                        modifier = Modifier.testTag("grant_ai_consent_button")
                    ) {
                        Text("Concordar e continuar")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenInterviewPractice, modifier = Modifier.weight(1f)) {
                        Text("Praticar entrevista")
                    }
                    OutlinedButton(onClick = onOpenResumeHub, modifier = Modifier.weight(1f)) {
                        Text("Meus curriculos")
                    }
                }
            }
            return
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AssistChip(
                        onClick = { onSendMessage("Quero vagas remotas de Kotlin ou React que aceitem Brasil", focusedJob) },
                        label = { Text("Encontrar vagas") },
                        leadingIcon = { Icon(Icons.Filled.FilterAlt, contentDescription = null) }
                    )
                    AssistChip(
                        onClick = {
                            if (focusedJob != null) {
                                onSendMessage("Explique os requisitos e a compatibilidade desta vaga", focusedJob)
                            } else {
                                onSendMessage("Como avaliar requisitos de uma vaga remota?", null)
                            }
                        },
                        label = { Text("Entender uma vaga") }
                    )
                    AssistChip(
                        onClick = onOpenInterviewPractice,
                        label = { Text("Praticar entrevista") },
                        leadingIcon = { Icon(Icons.Filled.RecordVoiceOver, contentDescription = null) }
                    )
                    AssistChip(
                        onClick = onOpenResumeHub,
                        label = { Text("Criar ou revisar curriculo") },
                        leadingIcon = { Icon(Icons.Filled.Description, contentDescription = null) }
                    )
                }
            }

            if (messages.isEmpty()) {
                item {
                    CareerHubCard {
                        Text("Como posso apoiar sua busca hoje?", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Peca para transformar sua intencao em filtros editaveis, explicar requisitos de uma vaga, praticar entrevista por texto ou revisar seu curriculo sem inventar qualificacoes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    val bg = when {
                        msg.isError -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                        msg.isUser -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        else -> MaterialTheme.colorScheme.surface
                    }
                    CareerHubCard(containerColor = bg) {
                        Text(
                            text = when {
                                msg.isError -> "Erro no servico de IA"
                                msg.isUser -> "Voce"
                                else -> "Assistente CareerHub"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (msg.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(msg.text, style = MaterialTheme.typography.bodyMedium)

                        if (msg.isError) {
                            val lastUserPrompt = messages.lastOrNull { it.isUser }?.text
                            if (!lastUserPrompt.isNullOrBlank()) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedButton(onClick = { onSendMessage(lastUserPrompt, focusedJob) }) {
                                    Text("Tentar novamente")
                                }
                            }
                        }

                        msg.proposedFilters?.let { filters ->
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { onApplyProposedFilters(filters) }) {
                                Text("Revisar e aplicar filtros em Buscar")
                            }
                        }

                        if (msg.referencedJobId != null && msg.referencedJobTitle != null) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = { onOpenJobDetail(msg.referencedJobId) }) {
                                Text("Abrir vaga: ${msg.referencedJobTitle}")
                            }
                        }
                    }
                }
            }

            if (isLoading) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                        CircularProgressIndicator()
                        Spacer(Modifier.width(8.dp))
                        Text("Elaborando resposta...")
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier
                    .weight(1f)
                    .testTag("assistant_input_field"),
                placeholder = { Text("Pergunte sobre busca, vaga, entrevista ou curriculo...") },
                maxLines = 3
            )
            IconButton(
                onClick = {
                    val q = inputText
                    inputText = ""
                    onSendMessage(q, focusedJob)
                },
                enabled = inputText.isNotBlank() && !isLoading,
                modifier = Modifier.testTag("assistant_send_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar mensagem")
            }
        }
    }
}
