package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WorkOutline
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AppNotificationItem
import com.example.model.CandidateProfile
import com.example.model.Job
import com.example.model.JobApplicationItem
import com.example.model.JobMatchEvaluation
import com.example.model.SavedJobItem
import com.example.model.UiState
import com.example.ui.components.CareerHubCard
import com.example.ui.components.JobCard

@Composable
fun HojeScreen(
    profile: CandidateProfile,
    liveJobsState: UiState<List<Job>>,
    recommendations: List<JobMatchEvaluation>,
    savedJobs: List<SavedJobItem>,
    applications: List<JobApplicationItem>,
    notifications: List<AppNotificationItem>,
    onQuickSearch: (String) -> Unit,
    onOpenOnboarding: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenJobDetail: (String) -> Unit,
    onToggleSaveJob: (Job) -> Unit,
    onOpenCandidaturas: () -> Unit,
    onCompleteNextAction: (JobApplicationItem, Boolean) -> Unit,
    onDismissNextAction: (JobApplicationItem) -> Unit,
    onRetryFetch: () -> Unit
) {
    var quickQuery by remember { mutableStateOf("") }
    val unreadCount = notifications.count { !it.isRead }
    val activeApps = applications.filter { it.status.name !in listOf("ENCERRADA", "OFERTA") }
    val pendingActionApp = applications.firstOrNull { it.nextAction.isNotBlank() && !it.nextActionDone }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("hoje_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ola, candidato(a)",
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Vagas remotas verificadas e proximos passos",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onOpenNotifications,
                        modifier = Modifier.testTag("notifications_bell_button")
                    ) {
                        BadgedBox(
                            badge = {
                                if (unreadCount > 0) {
                                    Badge { Text(unreadCount.toString()) }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Notifications,
                                contentDescription = "Notificacoes e alertas"
                            )
                        }
                    }
                    TextButton(onClick = onOpenProfile, modifier = Modifier.testTag("hoje_profile_link")) {
                        Text("Perfil")
                    }
                }
            }
        }

        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 1.dp
            ) {
                Column {
                    Image(
                        painter = painterResource(id = R.drawable.img_hoje_hero),
                        contentDescription = "Ilustracao de caminhos de carreira remota",
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(128.dp)
                            .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)),
                        contentScale = ContentScale.Crop
                    )
                    Column(modifier = Modifier.padding(16.dp)) {
                        OutlinedTextField(
                            value = quickQuery,
                            onValueChange = { quickQuery = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("hoje_quick_search_input"),
                            placeholder = { Text("Buscar cargo, tecnologia ou empresa...") },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(
                                    onClick = { onQuickSearch(quickQuery) },
                                    modifier = Modifier.testTag("hoje_quick_search_submit")
                                ) {
                                    Icon(Icons.Filled.Search, contentDescription = "Buscar vagas")
                                }
                            }
                        )
                    }
                }
            }
        }

        item {
            CareerHubCard(modifier = Modifier.testTag("hoje_profile_summary_card")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Resumo da sua busca",
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(onClick = onOpenOnboarding, modifier = Modifier.testTag("hoje_edit_search_profile")) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (profile.onboardingCompleted) "Editar" else "Configurar")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Cargo: ${profile.targetRole.ifBlank { "Nao informado" }} (${profile.seniority})",
                    style = MaterialTheme.typography.bodyMedium
                )
                Text(
                    text = "Residencia: ${profile.residenceCountry.ifBlank { "Nao informado" }} • Modalidade: ${profile.workModes.joinToString(", ").ifBlank { "Nao informado" }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (pendingActionApp != null) {
            item {
                CareerHubCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    modifier = Modifier.testTag("hoje_next_action_card")
                ) {
                    Text(
                        text = "Proxima acao aprovada",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = pendingActionApp.nextAction,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Vinculada a: ${pendingActionApp.jobTitle} (${pendingActionApp.company})",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onCompleteNextAction(pendingActionApp, true) }) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Concluir")
                        }
                        OutlinedButton(onClick = onOpenCandidaturas) {
                            Text("Editar")
                        }
                        TextButton(onClick = { onDismissNextAction(pendingActionApp) }) {
                            Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Dispensar")
                        }
                    }
                }
            }
        }

        if (activeApps.isNotEmpty()) {
            item {
                CareerHubCard(onClick = onOpenCandidaturas, modifier = Modifier.testTag("hoje_applications_card")) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.WorkOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text("Candidaturas em andamento", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${activeApps.size} processo(s) no pipeline • Toque para atualizar",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recomendacoes verificadas (ate 3)",
                    style = MaterialTheme.typography.titleLarge
                )
                TextButton(onClick = { onQuickSearch("") }) {
                    Text("Explorar todas")
                }
            }
        }

        when (liveJobsState) {
            is UiState.Loading -> {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(8.dp))
                            Text("Verificando vagas ativas nas fontes oficiais...")
                        }
                    }
                }
            }
            is UiState.Error -> {
                item {
                    CareerHubCard {
                        Text("Falha ao carregar vagas ao vivo", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(liveJobsState.message, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onRetryFetch) { Text("Tentar novamente") }
                            OutlinedButton(onClick = { onQuickSearch("") }) { Text("Ver empresas e boards") }
                        }
                    }
                }
            }
            is UiState.Success -> {
                if (recommendations.isEmpty()) {
                    item {
                        CareerHubCard {
                            Image(
                                painter = painterResource(id = R.drawable.img_empty_state),
                                contentDescription = null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(140.dp)
                                    .clip(MaterialTheme.shapes.small),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "Nenhuma recomendacao confirmada no momento",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "Nenhuma vaga com confirmacao oficial aberta nos ultimos 7 dias (ATS oficial ou catalogo Supabase). Vagas de agregadores permanecem como 'Disponibilidade nao confirmada' e podem ser exploradas em Buscar.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = onOpenOnboarding) { Text("Configurar minha busca") }
                                OutlinedButton(onClick = { onQuickSearch("") }) { Text("Explorar vagas") }
                            }
                        }
                    }
                } else {
                    items(recommendations, key = { it.job.id }) { eval ->
                        JobCard(
                            evaluation = eval,
                            isSaved = savedJobs.any { it.job.id == eval.job.id },
                            onOpenDetail = { onOpenJobDetail(eval.job.id) },
                            onToggleSave = { onToggleSaveJob(eval.job) }
                        )
                    }
                }
            }
        }
    }
}
