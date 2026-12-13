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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.model.ApplicationStatus
import com.example.model.JobApplicationItem
import com.example.ui.components.CareerHubCard
import com.example.ui.components.ExternalSiteConfirmDialog
import com.example.ui.components.formatDateShortPt
import com.example.ui.components.openExternalBrowser

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CandidaturasScreen(
    applications: List<JobApplicationItem>,
    onUpdateApplication: (JobApplicationItem) -> Unit,
    onDeleteApplication: (Long) -> Unit,
    onOpenInterviewPractice: (String) -> Unit,
    onOpenReflection: (Long) -> Unit,
    onExploreJobs: () -> Unit
) {
    val context = LocalContext.current
    var statusFilter by remember { mutableStateOf<ApplicationStatus?>(null) }
    var editingApp by remember { mutableStateOf<JobApplicationItem?>(null) }
    var pendingExternalApp by remember { mutableStateOf<JobApplicationItem?>(null) }

    val filtered = remember(applications, statusFilter) {
        if (statusFilter == null) applications else applications.filter { it.status == statusFilter }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("candidaturas_screen")
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text("Candidaturas", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Voce controla todas as etapas manualmente. Nada e alterado sem sua confirmacao.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = statusFilter == null,
                        onClick = { statusFilter = null },
                        label = { Text("Todas (${applications.size})") }
                    )
                }
                items(ApplicationStatus.entries) { st ->
                    val count = applications.count { it.status == st }
                    FilterChip(
                        selected = statusFilter == st,
                        onClick = { statusFilter = st },
                        label = { Text("${st.labelPt} ($count)") }
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (applications.isEmpty()) {
                item {
                    CareerHubCard {
                        Text("Nenhuma candidatura registrada", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Salve uma vaga na aba Buscar ou abra o link oficial e registre manualmente quando enviar sua candidatura.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onExploreJobs) { Text("Explorar vagas") }
                    }
                }
            } else if (filtered.isEmpty()) {
                item {
                    CareerHubCard {
                        Text("Nenhuma candidatura com o filtro selecionado.", style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { statusFilter = null }) { Text("Mostrar todas") }
                    }
                }
            } else {
                items(filtered, key = { it.id }) { app ->
                    CareerHubCard(
                        onClick = { editingApp = app },
                        modifier = Modifier.testTag("application_card_${app.id}")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(app.jobTitle, style = MaterialTheme.typography.titleMedium)
                                Text(app.company, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = MaterialTheme.shapes.extraSmall
                            ) {
                                Text(
                                    app.status.labelPt,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Atualizada: ${formatDateShortPt(app.updatedAtMillis)} • Fonte: ${app.sourceName}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (app.nextAction.isNotBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Proxima acao${if (app.nextActionDone) " (concluida)" else ""}: ${app.nextAction}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        if (app.notes.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text("Notas: ${app.notes}", style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                        }
                        Spacer(Modifier.height(10.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { editingApp = app }) { Text("Atualizar etapa") }
                            if (app.applyUrl.isNotBlank()) {
                                TextButton(onClick = { pendingExternalApp = app }) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Abrir vaga")
                                }
                            }
                            if (app.status == ApplicationStatus.ENTREVISTA) {
                                Button(onClick = { onOpenInterviewPractice(app.jobId) }) {
                                    Icon(Icons.Filled.RecordVoiceOver, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Preparar entrevista")
                                }
                            }
                            if (app.status == ApplicationStatus.OFERTA || app.status == ApplicationStatus.ENCERRADA) {
                                Button(onClick = { onOpenReflection(app.id) }) {
                                    Icon(Icons.Filled.Psychology, contentDescription = null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Refletir sobre candidatura")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingApp?.let { app ->
        var selectedStatus by remember(app.id) { mutableStateOf(app.status) }
        var notes by remember(app.id) { mutableStateOf(app.notes) }
        var interviewDt by remember(app.id) { mutableStateOf(app.interviewDateTime) }
        var interviewTz by remember(app.id) { mutableStateOf(app.interviewTimezone) }
        var interviewLink by remember(app.id) { mutableStateOf(app.interviewLink) }
        var interviewNotes by remember(app.id) { mutableStateOf(app.interviewNotes) }
        var interviewReminder by remember(app.id) { mutableStateOf(app.interviewReminderEnabled) }
        var closedReason by remember(app.id) { mutableStateOf(app.closedReason) }

        ModalBottomSheet(onDismissRequest = { editingApp = null }) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(app.jobTitle, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        IconButton(onClick = {
                            onDeleteApplication(app.id)
                            editingApp = null
                        }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remover candidatura")
                        }
                    }
                    Text("Escolha o status manualmente:", style = MaterialTheme.typography.labelLarge)
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        ApplicationStatus.entries.forEach { st ->
                            FilterChip(
                                selected = selectedStatus == st,
                                onClick = { selectedStatus = st },
                                label = { Text(st.labelPt) }
                            )
                        }
                    }
                }

                if (selectedStatus == ApplicationStatus.ENTREVISTA) {
                    item {
                        Text("Detalhes opcionais da entrevista", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = interviewDt,
                            onValueChange = { interviewDt = it },
                            label = { Text("Data e horario (opcional)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = interviewTz,
                            onValueChange = { interviewTz = it },
                            label = { Text("Fuso horario (opcional)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = interviewLink,
                            onValueChange = { interviewLink = it },
                            label = { Text("Link externo da entrevista (opcional)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = interviewNotes,
                            onValueChange = { interviewNotes = it },
                            label = { Text("Notas de preparacao para entrevista (opcional)") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = interviewReminder, onCheckedChange = { interviewReminder = it })
                            Text("Criar lembrete interno no CareerHub")
                        }
                    }
                }

                if (selectedStatus == ApplicationStatus.ENCERRADA) {
                    item {
                        OutlinedTextField(
                            value = closedReason,
                            onValueChange = { closedReason = it },
                            label = { Text("Motivo do encerramento (opcional: rejeitada, retirada, expirada)") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                item {
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notas pessoais (opcional)") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 2
                    )
                }

                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 24.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(onClick = { editingApp = null }) { Text("Cancelar") }
                        Button(onClick = {
                            onUpdateApplication(
                                app.copy(
                                    status = selectedStatus,
                                    notes = notes,
                                    interviewDateTime = interviewDt,
                                    interviewTimezone = interviewTz,
                                    interviewLink = interviewLink,
                                    interviewNotes = interviewNotes,
                                    interviewReminderEnabled = interviewReminder,
                                    closedReason = closedReason
                                )
                            )
                            editingApp = null
                        }) { Text("Salvar alteracoes") }
                    }
                }
            }
        }
    }

    pendingExternalApp?.let { app ->
        ExternalSiteConfirmDialog(
            siteLabel = app.company,
            url = app.applyUrl,
            onConfirm = {
                pendingExternalApp = null
                openExternalBrowser(context, app.applyUrl)
            },
            onDismiss = { pendingExternalApp = null }
        )
    }
}
