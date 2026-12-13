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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.unit.dp
import com.example.data.ai.AiReflectionResponse
import com.example.model.JobApplicationItem
import com.example.ui.components.AiServiceNoticeBanner
import com.example.ui.components.CareerHubCard

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApplicationReflectionScreen(
    application: JobApplicationItem?,
    reflection: AiReflectionResponse?,
    isLoading: Boolean,
    errorMessage: String?,
    aiConsentGranted: Boolean,
    aiNotice: String,
    onGrantAiConsent: (Boolean) -> Unit,
    onBack: () -> Unit,
    onSaveFeedbackAndGenerate: (JobApplicationItem) -> Unit,
    onSaveNextAction: (JobApplicationItem, String) -> Unit
) {
    if (application == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Reflexao da candidatura") },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                        }
                    }
                )
            }
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).padding(24.dp)) {
                Text("Candidatura nao encontrada.")
            }
        }
        return
    }

    var companyFeedback by remember(application.id) { mutableStateOf(application.companyFeedback) }
    var personalReflection by remember(application.id) { mutableStateOf(application.personalReflection) }
    var editedActionText by remember { mutableStateOf("") }
    var actionSaved by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Refletir sobre candidatura") },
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
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                AiServiceNoticeBanner(text = aiNotice)
            }

            if (!aiConsentGranted) {
                item {
                    CareerHubCard {
                        Text("Consentimento para enviar reflexao a IA", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Sua reflexao e privada. Autorize o envio contextual dos campos abaixo antes de gerar sugestoes de proximos passos com IA.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { onGrantAiConsent(true) }) {
                            Text("Autorizar analise de reflexao")
                        }
                    }
                }
            }

            item {
                CareerHubCard {
                    Text("${application.jobTitle} (${application.company})", style = MaterialTheme.typography.titleMedium)
                    Text("Status atual: ${application.status.labelPt}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Este registro e opcional e privado. Sem feedback da empresa, nunca inferimos motivo de rejeicao ou capacidade profissional.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = companyFeedback,
                        onValueChange = { companyFeedback = it },
                        label = { Text("Retorno real recebido da empresa (opcional)") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = personalReflection,
                        onValueChange = { personalReflection = it },
                        label = { Text("Sua reflexao: o que foi facil ou dificil (opcional)") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            actionSaved = false
                            onSaveFeedbackAndGenerate(
                                application.copy(
                                    companyFeedback = companyFeedback,
                                    personalReflection = personalReflection
                                )
                            )
                        },
                        enabled = !isLoading && aiConsentGranted,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Gerar proximos passos praticos")
                    }
                }
            }

            if (isLoading) {
                item { CircularProgressIndicator() }
            }

            errorMessage?.let { err ->
                item {
                    CareerHubCard(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)) {
                        Text("Falha ao gerar reflexao", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                        Spacer(Modifier.height(4.dp))
                        Text(err, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            reflection?.let { res ->
                item {
                    CareerHubCard {
                        Text("Analise baseada em evidencias", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(res.summary, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        res.evidenceBreakdown.forEach { ev ->
                            Text("• $ev", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                item {
                    Text("Sugestoes de proxima acao (ate 3 — escolha se quer salvar)", style = MaterialTheme.typography.titleMedium)
                }

                res.suggestedActions.forEach { action ->
                    item {
                        CareerHubCard {
                            Text(action.title, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(action.evidenceSource, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    editedActionText = action.title
                                    onSaveNextAction(
                                        application.copy(
                                            companyFeedback = companyFeedback,
                                            personalReflection = personalReflection
                                        ),
                                        action.title
                                    )
                                    actionSaved = true
                                }) {
                                    Text("Salvar como Proxima acao")
                                }
                                TextButton(onClick = { editedActionText = action.title }) {
                                    Text("Editar texto")
                                }
                            }
                        }
                    }
                }

                if (editedActionText.isNotBlank()) {
                    item {
                        CareerHubCard {
                            OutlinedTextField(
                                value = editedActionText,
                                onValueChange = { editedActionText = it },
                                label = { Text("Editar proxima acao antes de salvar") },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    onSaveNextAction(
                                        application.copy(
                                            companyFeedback = companyFeedback,
                                            personalReflection = personalReflection
                                        ),
                                        editedActionText
                                    )
                                    actionSaved = true
                                }) {
                                    Text("Confirmar Proxima acao")
                                }
                                OutlinedButton(onClick = { editedActionText = "" }) { Text("Descartar") }
                            }
                        }
                    }
                }

                if (actionSaved) {
                    item {
                        Text(
                            "Proxima acao salva na candidatura e exibida na tela Hoje.",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}
