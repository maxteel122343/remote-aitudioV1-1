package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.example.model.CandidateProfile
import com.example.model.CompanyProfile
import com.example.model.Job
import com.example.model.JobBoard
import com.example.model.JobFreshnessStatus
import com.example.model.JobMatchEvaluation
import com.example.model.JobSortOrder
import com.example.model.SavedJobItem
import com.example.model.SavedSearchItem
import com.example.model.SearchFilters
import com.example.model.UiState
import com.example.ui.components.CareerHubCard
import com.example.ui.components.ExternalSiteConfirmDialog
import com.example.ui.components.JobCard
import com.example.ui.components.openExternalBrowser

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BuscarScreen(
    filters: SearchFilters,
    profile: CandidateProfile,
    liveJobsState: UiState<List<Job>>,
    searchResults: List<JobMatchEvaluation>,
    savedJobs: List<SavedJobItem>,
    savedSearches: List<SavedSearchItem>,
    companies: List<CompanyProfile>,
    jobBoards: List<JobBoard>,
    onUpdateFilters: ((SearchFilters) -> SearchFilters) -> Unit,
    onClearFilters: () -> Unit,
    onRetryFetch: () -> Unit,
    onOpenJobDetail: (String) -> Unit,
    onToggleSaveJob: (Job) -> Unit,
    onSaveSearch: (String, Boolean, String) -> Unit,
    onToggleSearchAlert: (SavedSearchItem, Boolean, String) -> Unit,
    onDeleteSavedSearch: (Long) -> Unit,
    onOpenCompanyDetail: (String, String) -> Unit
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Resultados, 1=Salvas, 2=Empresas & Boards
    var showFiltersSheet by remember { mutableStateOf(false) }
    var showSaveSearchDialog by remember { mutableStateOf(false) }
    var boardCategoryFilter by remember { mutableStateOf("brazilian") }
    var pendingBoardLink by remember { mutableStateOf<JobBoard?>(null) }

    val activeChips = filters.activeChips()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("buscar_screen")
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Buscar vagas", style = MaterialTheme.typography.headlineMedium)
                Row {
                    IconButton(onClick = onRetryFetch, modifier = Modifier.testTag("buscar_refresh_button")) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Atualizar vagas")
                    }
                    IconButton(
                        onClick = { showSaveSearchDialog = true },
                        modifier = Modifier.testTag("save_search_button")
                    ) {
                        Icon(Icons.Filled.BookmarkAdd, contentDescription = "Salvar busca como alerta")
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                val tabs = listOf("Resultados", "Salvas (${savedJobs.size})", "Diretorio")
                tabs.forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = tabs.size),
                        modifier = Modifier.testTag("buscar_tab_$idx")
                    ) {
                        Text(label, maxLines = 1)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = filters.query,
                    onValueChange = { q -> onUpdateFilters { it.copy(query = q) } },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("buscar_query_input"),
                    placeholder = { Text("Cargo, empresa, tecnologia...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    singleLine = true
                )
                if (selectedTab == 0) {
                    OutlinedButton(
                        onClick = { showFiltersSheet = true },
                        modifier = Modifier.testTag("buscar_filters_button")
                    ) {
                        Icon(Icons.Filled.FilterList, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Filtros")
                    }
                }
            }
        }

        when (selectedTab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (activeChips.isNotEmpty()) {
                        item {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                activeChips.forEach { (key, label) ->
                                    InputChip(
                                        selected = true,
                                        onClick = {
                                            onUpdateFilters { cur ->
                                                when (key) {
                                                    "country" -> cur.copy(eligibleCountry = "")
                                                    "workMode" -> cur.copy(workMode = "")
                                                    "contract" -> cur.copy(contractType = "")
                                                    "seniority" -> cur.copy(seniority = "")
                                                    "tech" -> cur.copy(technology = "")
                                                    "lang" -> cur.copy(language = "")
                                                    "tz" -> cur.copy(timezone = "")
                                                    "salary" -> cur.copy(onlyWithSalary = false)
                                                    "unconfirmed" -> cur.copy(includeUnconfirmed = false)
                                                    else -> cur
                                                }
                                            }
                                        },
                                        label = { Text(label) },
                                        trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Remover filtro", modifier = Modifier.size(16.dp)) }
                                    )
                                }
                                TextButton(onClick = onClearFilters, modifier = Modifier.testTag("clear_filters_button")) {
                                    Text("Limpar filtros")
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
                                text = "${searchResults.size} vaga(s)",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                JobSortOrder.entries.forEach { order ->
                                    FilterChip(
                                        selected = filters.sortOrder == order,
                                        onClick = { onUpdateFilters { it.copy(sortOrder = order) } },
                                        label = { Text(order.labelPt) }
                                    )
                                }
                            }
                        }
                    }

                    when (liveJobsState) {
                        is UiState.Loading -> {
                            item {
                                Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                        is UiState.Error -> {
                            item {
                                CareerHubCard {
                                    Text("Falha de conexao", style = MaterialTheme.typography.titleMedium)
                                    Text(liveJobsState.message, style = MaterialTheme.typography.bodyMedium)
                                    Spacer(Modifier.height(10.dp))
                                    Button(onClick = onRetryFetch) { Text("Tentar novamente") }
                                }
                            }
                        }
                        is UiState.Success -> {
                            if (searchResults.isEmpty()) {
                                item {
                                    CareerHubCard {
                                        Text("Nenhum resultado com os filtros atuais", style = MaterialTheme.typography.titleMedium)
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            "Sugestoes: remova restricoes de tecnologia/senioridade, limpe filtros ou ative a exibicao opcional de vagas sem confirmacao oficial (agregadores ou verificacao > 7 dias).",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(onClick = onClearFilters) { Text("Limpar filtros") }
                                            if (!filters.includeUnconfirmed) {
                                                Button(onClick = {
                                                    onUpdateFilters { it.copy(includeUnconfirmed = true) }
                                                }) { Text("Incluir nao confirmadas") }
                                            }
                                        }
                                    }
                                }
                            } else {
                                items(searchResults, key = { it.job.id }) { eval ->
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

            1 -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (savedSearches.isNotEmpty()) {
                        item {
                            Text("Buscas salvas e alertas (opt-in)", style = MaterialTheme.typography.titleMedium)
                        }
                        items(savedSearches, key = { "search_${it.id}" }) { ss ->
                            CareerHubCard {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(ss.name, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "Frequencia: ${ss.frequency} • Canal interno",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = ss.alertsEnabled,
                                        onCheckedChange = { onToggleSearchAlert(ss, it, ss.frequency) }
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(onClick = {
                                        onUpdateFilters { ss.filters }
                                        selectedTab = 0
                                    }) { Text("Aplicar filtros") }
                                    TextButton(onClick = { onDeleteSavedSearch(ss.id) }) { Text("Excluir") }
                                }
                            }
                        }
                    }

                    item {
                        Text("Vagas salvas (${savedJobs.size})", style = MaterialTheme.typography.titleMedium)
                    }
                    if (savedJobs.isEmpty()) {
                        item {
                            CareerHubCard {
                                Text("Nenhuma vaga salva ainda.", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    } else {
                        items(savedJobs, key = { "saved_${it.job.id}" }) { saved ->
                            val eval = MatchingEngine.evaluateJob(saved.job, profile)
                            JobCard(
                                evaluation = eval,
                                isSaved = true,
                                onOpenDetail = { onOpenJobDetail(saved.job.id) },
                                onToggleSave = { onToggleSaveJob(saved.job) }
                            )
                        }
                    }
                }
            }

            2 -> {
                val filteredCompanies = remember(companies, filters.query) {
                    val q = filters.query.trim().lowercase()
                    companies.filter { c ->
                        q.isBlank() || c.name.lowercase().contains(q) ||
                            c.technologies.any { it.lowercase().contains(q) } ||
                            c.regionDetails.lowercase().contains(q)
                    }.take(60)
                }
                val filteredBoards = remember(jobBoards, boardCategoryFilter, filters.query) {
                    val q = filters.query.trim().lowercase()
                    jobBoards.filter { b ->
                        (boardCategoryFilter == "all" || boardCategoryFilter in b.categories) &&
                            (q.isBlank() || b.name.lowercase().contains(q) || b.description.lowercase().contains(q))
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        CareerHubCard(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)) {
                            Text(
                                "Fontes de descoberta (JobList e remoteintech.company)",
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "Listas e diretorios de empresas nao comprovam vagas abertas no momento. Use os links oficiais para conferir oportunidades atuais.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    item {
                        Text("Job Boards (${filteredBoards.size})", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("brazilian" to "Brasil", "global" to "Globais", "agency" to "Agencias", "all" to "Todos").forEach { (cat, label) ->
                                FilterChip(
                                    selected = boardCategoryFilter == cat,
                                    onClick = { boardCategoryFilter = cat },
                                    label = { Text(label) }
                                )
                            }
                        }
                    }

                    items(filteredBoards, key = { "board_${it.name}_${it.url}" }) { board ->
                        CareerHubCard(onClick = { pendingBoardLink = board }) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(board.name, style = MaterialTheme.typography.titleMedium)
                                    if (board.description.isNotBlank()) {
                                        Text(
                                            board.description,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        board.categories.joinToString(", "),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = "Abrir site externo")
                            }
                        }
                    }

                    item {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Diretorio de empresas remotas (${filteredCompanies.size} exibidas de ${companies.size})",
                            style = MaterialTheme.typography.titleMedium
                        )
                    }

                    items(filteredCompanies, key = { "comp_${it.slug}" }) { comp ->
                        CareerHubCard(onClick = { onOpenCompanyDetail(comp.slug, comp.name) }) {
                            Text(comp.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Politica remota: ${comp.remotePolicy} • Regiao: ${comp.region}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (comp.description.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    comp.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showFiltersSheet) {
        ModalBottomSheet(onDismissRequest = { showFiltersSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Filtros de busca", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = filters.eligibleCountry,
                    onValueChange = { v -> onUpdateFilters { it.copy(eligibleCountry = v) } },
                    label = { Text("Pais onde pode trabalhar (ex.: Brasil, LATAM, Global)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = filters.technology,
                    onValueChange = { v -> onUpdateFilters { it.copy(technology = v) } },
                    label = { Text("Tecnologia / competencia") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = filters.seniority,
                    onValueChange = { v -> onUpdateFilters { it.copy(seniority = v) } },
                    label = { Text("Senioridade (Junior, Pleno, Senior, Lead)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = filters.workMode,
                    onValueChange = { v -> onUpdateFilters { it.copy(workMode = v) } },
                    label = { Text("Modalidade (ex.: Remoto, Hibrido)") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = filters.contractType,
                    onValueChange = { v -> onUpdateFilters { it.copy(contractType = v) } },
                    label = { Text("Tipo de contrato") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = filters.language,
                    onValueChange = { v -> onUpdateFilters { it.copy(language = v) } },
                    label = { Text("Idioma") },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = filters.timezone,
                    onValueChange = { v -> onUpdateFilters { it.copy(timezone = v) } },
                    label = { Text("Fuso horario (ex.: Americas, UTC-3, Flexivel)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = filters.onlyWithSalary,
                        onCheckedChange = { c -> onUpdateFilters { it.copy(onlyWithSalary = c) } }
                    )
                    Text("Somente com faixa salarial informada")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = filters.includeUnconfirmed,
                        onCheckedChange = { c -> onUpdateFilters { it.copy(includeUnconfirmed = c) } }
                    )
                    Text("Incluir vagas com disponibilidade nao confirmada (> 7 dias)")
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = {
                        onClearFilters()
                        showFiltersSheet = false
                    }) { Text("Limpar tudo") }
                    Button(onClick = { showFiltersSheet = false }) { Text("Aplicar") }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showSaveSearchDialog) {
        var name by remember { mutableStateOf(filters.query.ifBlank { "Busca remota Brasil" }) }
        var optInAlerts by remember { mutableStateOf(false) }
        var frequency by remember { mutableStateOf("Diario") }
        AlertDialog(
            onDismissRequest = { showSaveSearchDialog = false },
            title = { Text("Salvar busca e alertas") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nome da busca") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = optInAlerts, onCheckedChange = { optInAlerts = it })
                        Text("Receber alertas internos quando houver vagas ativas confirmadas")
                    }
                    if (optInAlerts) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("Diario", "Resumo semanal").forEach { freq ->
                                FilterChip(
                                    selected = frequency == freq,
                                    onClick = { frequency = freq },
                                    label = { Text(freq) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveSearch(name, optInAlerts, frequency)
                    showSaveSearchDialog = false
                }) { Text("Salvar busca") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveSearchDialog = false }) { Text("Cancelar") }
            }
        )
    }

    pendingBoardLink?.let { board ->
        ExternalSiteConfirmDialog(
            siteLabel = board.name,
            url = board.url,
            onConfirm = {
                pendingBoardLink = null
                openExternalBrowser(context, board.url)
            },
            onDismiss = { pendingBoardLink = null }
        )
    }
}
