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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.repository.MatchingEngine
import com.example.model.CandidateProfile
import com.example.model.CompanyProfile
import com.example.model.Job
import com.example.ui.components.CareerHubCard
import com.example.ui.components.ExternalSiteConfirmDialog
import com.example.ui.components.JobCard
import com.example.ui.components.openExternalBrowser

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CompanyDetailScreen(
    company: CompanyProfile?,
    fallbackName: String,
    relatedJobs: List<Job>,
    profile: CandidateProfile,
    savedJobIds: Set<String>,
    onBack: () -> Unit,
    onOpenJobDetail: (String) -> Unit,
    onToggleSaveJob: (Job) -> Unit
) {
    val context = LocalContext.current
    var pendingUrl by remember { mutableStateOf<Pair<String, String>?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(company?.name ?: fallbackName) },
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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (company == null) {
                item {
                    CareerHubCard {
                        Text(fallbackName, style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Esta empresa nao consta com perfil factual detalhado no diretorio local (remoteintech.company). Consulte diretamente a origem da vaga.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                item {
                    CareerHubCard {
                        Text(company.name, style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Fonte de terceiros: ${company.sourceName} (atualizado em ${company.updatedAt.ifBlank { "data nao informada" }})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(10.dp))
                        if (company.description.isNotBlank()) {
                            Text(company.description, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(10.dp))
                        }
                        Text("Politica remota declarada: ${company.remotePolicy}", style = MaterialTheme.typography.bodyMedium)
                        if (company.remoteDetails.isNotBlank()) {
                            Text(company.remoteDetails, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("Regiao / localizacao: ${company.regionDetails.ifBlank { company.region }}", style = MaterialTheme.typography.bodyMedium)
                        Text("Porte informado: ${company.companySize}", style = MaterialTheme.typography.bodyMedium)

                        if (company.technologies.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                company.technologies.forEach { tech ->
                                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.extraSmall) {
                                        Text(tech, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (company.careersUrl.isNotBlank()) {
                                Button(onClick = { pendingUrl = "Pagina de carreiras (${company.name})" to company.careersUrl }) {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Carreiras oficial")
                                }
                            }
                            if (company.website.isNotBlank()) {
                                OutlinedButton(onClick = { pendingUrl = "Site oficial (${company.name})" to company.website }) {
                                    Text("Site")
                                }
                            }
                        }
                    }
                }
            }

            if (relatedJobs.isNotEmpty()) {
                item {
                    Text("Vagas relacionadas encontradas (${relatedJobs.size})", style = MaterialTheme.typography.titleLarge)
                }
                items(relatedJobs, key = { it.id }) { job ->
                    JobCard(
                        evaluation = MatchingEngine.evaluateJob(job, profile),
                        isSaved = job.id in savedJobIds,
                        onOpenDetail = { onOpenJobDetail(job.id) },
                        onToggleSave = { onToggleSaveJob(job) }
                    )
                }
            }
        }
    }

    pendingUrl?.let { (label, url) ->
        ExternalSiteConfirmDialog(
            siteLabel = label,
            url = url,
            onConfirm = {
                pendingUrl = null
                openExternalBrowser(context, url)
            },
            onDismiss = { pendingUrl = null }
        )
    }
}
