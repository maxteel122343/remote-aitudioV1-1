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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.supabase.SupabaseSession
import com.example.model.AppNotificationItem
import com.example.model.CandidateProfile
import com.example.ui.components.CareerHubCard
import com.example.ui.components.formatDateShortPt
import kotlinx.coroutines.launch

@Composable
fun PerfilScreen(
    profile: CandidateProfile,
    authSession: SupabaseSession?,
    isSupabaseConfigured: Boolean,
    onOpenAuth: () -> Unit,
    onSignOut: () -> Unit,
    onSaveProfile: (CandidateProfile) -> Unit,
    onOpenOnboarding: () -> Unit,
    onOpenResumeHub: () -> Unit,
    onClearAiHistory: () -> Unit,
    onExportJson: suspend () -> String,
    onDeleteAllData: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var targetRole by remember(profile) { mutableStateOf(profile.targetRole) }
    var seniority by remember(profile) { mutableStateOf(profile.seniority) }
    var skillsText by remember(profile) { mutableStateOf(profile.skills.joinToString(", ")) }
    var experienceSummary by remember(profile) { mutableStateOf(profile.experienceSummary) }
    var residenceCountry by remember(profile) { mutableStateOf(profile.residenceCountry) }
    var eligibleText by remember(profile) { mutableStateOf(profile.eligibleCountries.joinToString(", ")) }
    var workModesText by remember(profile) { mutableStateOf(profile.workModes.joinToString(", ")) }
    var contractTypesText by remember(profile) { mutableStateOf(profile.contractTypes.joinToString(", ")) }
    var languagesText by remember(profile) { mutableStateOf(profile.languages.joinToString(", ")) }
    var timezonePref by remember(profile) { mutableStateOf(profile.timezonePreference) }
    var salaryOptional by remember(profile) { mutableStateOf(profile.optionalSalaryRange) }
    var linksOptional by remember(profile) { mutableStateOf(profile.portfolioLinks.joinToString(", ")) }
    var aiConsent by remember(profile) { mutableStateOf(profile.aiConsentGranted) }
    var alertsEnabled by remember(profile) { mutableStateOf(profile.alertsEnabled) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var exportedJsonPreview by remember { mutableStateOf<String?>(null) }

    val filledFieldsCount = listOf(
        targetRole.isNotBlank(),
        seniority != "A definir" && seniority.isNotBlank(),
        skillsText.isNotBlank(),
        residenceCountry.isNotBlank(),
        languagesText.isNotBlank(),
        experienceSummary.isNotBlank()
    ).count { it }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("perfil_screen"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Perfil e preferencias", style = MaterialTheme.typography.headlineMedium)
                TextButton(onClick = onOpenOnboarding) { Text("Assistente de perfil") }
            }
        }

        item {
            CareerHubCard(modifier = Modifier.testTag("perfil_account_card")) {
                Text("Conta e sincronizacao (Supabase)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                if (authSession != null) {
                    Text(
                        "Conectado como: ${authSession.email}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Seu perfil, vagas salvas, candidaturas e curriculos privados sincronizam entre Android e Web.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onSignOut, modifier = Modifier.testTag("logout_button")) {
                        Text("Sair da conta")
                    }
                } else {
                    Text(
                        "Modo visitante: voce pode explorar vagas sem conta. Para salvar perfil, vagas, candidaturas e curriculos, entre ou crie uma conta.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!isSupabaseConfigured) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Variaveis SUPABASE_URL / SUPABASE_ANON_KEY nao configuradas neste build.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = onOpenAuth, modifier = Modifier.testTag("open_auth_button")) {
                        Text("Entrar ou criar conta")
                    }
                }
            }
        }

        item {
            CareerHubCard {
                Text("Orientacao de preenchimento ($filledFieldsCount de 6 campos centrais)", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { filledFieldsCount / 6f },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "Campos opcionais podem ficar em branco. Esta barra e apenas orientativa e nunca mede sua qualidade profissional.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            CareerHubCard(onClick = onOpenResumeHub, modifier = Modifier.testTag("perfil_resumes_card")) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Description, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Meus curriculos (PDF / DOCX)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Enviar arquivo, criar versoes em pt-BR ou ingles e exportar",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            CareerHubCard {
                Text("Dados profissionais", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = targetRole,
                    onValueChange = { targetRole = it },
                    label = { Text("Cargo ou area desejada") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = seniority,
                    onValueChange = { seniority = it },
                    label = { Text("Senioridade (ou 'A definir')") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = skillsText,
                    onValueChange = { skillsText = it },
                    label = { Text("Tecnologias / competencias (separadas por virgula)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = experienceSummary,
                    onValueChange = { experienceSummary = it },
                    label = { Text("Resumo de experiencias reais (opcional)") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = residenceCountry,
                    onValueChange = { residenceCountry = it },
                    label = { Text("Pais de residencia") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = eligibleText,
                    onValueChange = { eligibleText = it },
                    label = { Text("Paises/regioes em que pode trabalhar") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = workModesText,
                    onValueChange = { workModesText = it },
                    label = { Text("Modalidade desejada (ex.: 100% Remoto)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = contractTypesText,
                    onValueChange = { contractTypesText = it },
                    label = { Text("Tipo de contrato (ex.: CLT, PJ, Internacional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = languagesText,
                    onValueChange = { languagesText = it },
                    label = { Text("Idiomas") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = timezonePref,
                    onValueChange = { timezonePref = it },
                    label = { Text("Fuso horario") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = salaryOptional,
                    onValueChange = { salaryOptional = it },
                    label = { Text("Faixa salarial desejada (opcional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = linksOptional,
                    onValueChange = { linksOptional = it },
                    label = { Text("Links de portfolio/GitHub (opcional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        onSaveProfile(
                            profile.copy(
                                targetRole = targetRole.trim(),
                                seniority = seniority.trim().ifBlank { "A definir" },
                                skills = skillsText.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                experienceSummary = experienceSummary.trim(),
                                residenceCountry = residenceCountry.trim().ifBlank { "Brasil" },
                                eligibleCountries = eligibleText.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                workModes = workModesText.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                contractTypes = contractTypesText.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                languages = languagesText.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                timezonePreference = timezonePref.trim(),
                                optionalSalaryRange = salaryOptional.trim(),
                                portfolioLinks = linksOptional.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                aiConsentGranted = aiConsent,
                                alertsEnabled = alertsEnabled,
                                onboardingCompleted = true
                            )
                        )
                    },
                    modifier = Modifier.fillMaxWidth().testTag("save_profile_button")
                ) {
                    Text("Salvar perfil")
                }
            }
        }

        item {
            CareerHubCard {
                Text("Privacidade e controle de dados", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Permitir uso contextual no Assistente", modifier = Modifier.weight(1f))
                    Switch(
                        checked = aiConsent,
                        onCheckedChange = {
                            aiConsent = it
                            onSaveProfile(profile.copy(aiConsentGranted = it))
                        }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Alertas internos de buscas salvas", modifier = Modifier.weight(1f))
                    Switch(
                        checked = alertsEnabled,
                        onCheckedChange = {
                            alertsEnabled = it
                            onSaveProfile(profile.copy(alertsEnabled = it))
                        }
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onClearAiHistory, modifier = Modifier.weight(1f)) {
                        Text("Limpar chat da IA")
                    }
                    OutlinedButton(
                        onClick = { scope.launch { exportedJsonPreview = onExportJson() } },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Exportar dados")
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(
                    onClick = { showDeleteConfirm = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Icon(Icons.Filled.DeleteForever, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Excluir todos os meus dados (conta e dispositivo)")
                }
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Excluir todos os dados?") },
            text = { Text("Isso apagara perfil, vagas salvas, candidaturas, curriculos (incluindo arquivos no bucket privado) e sessoes salvas da sua conta e deste dispositivo.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteAllData()
                        showDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Excluir tudo") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancelar") }
            }
        )
    }

    exportedJsonPreview?.let { jsonText ->
        AlertDialog(
            onDismissRequest = { exportedJsonPreview = null },
            title = { Text("Exportacao dos dados do perfil") },
            text = { Text(jsonText) },
            confirmButton = {
                Button(onClick = { exportedJsonPreview = null }) { Text("Fechar") }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    initialProfile: CandidateProfile,
    onBack: () -> Unit,
    onConfirmAndGenerateSearch: (CandidateProfile) -> Unit
) {
    var step by remember { mutableIntStateOf(0) } // 0..6 = 7 questions, 7 = editable summary
    var role by remember { mutableStateOf(initialProfile.targetRole) }
    var seniority by remember { mutableStateOf(initialProfile.seniority) }
    var skills by remember { mutableStateOf(initialProfile.skills.joinToString(", ")) }
    var residence by remember { mutableStateOf(initialProfile.residenceCountry.ifBlank { "Brasil" }) }
    var workMode by remember { mutableStateOf(initialProfile.workModes.firstOrNull() ?: "100% Remoto") }
    var contractType by remember { mutableStateOf(initialProfile.contractTypes.firstOrNull() ?: "CLT / PJ") }
    var languages by remember { mutableStateOf(initialProfile.languages.joinToString(", ")) }
    var timezonePref by remember { mutableStateOf(initialProfile.timezonePreference.ifBlank { "America/Sao_Paulo (UTC-3)" }) }
    var salaryOpt by remember { mutableStateOf(initialProfile.optionalSalaryRange) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (step < 7) "Configurar busca (${step + 1}/7)" else "Revisar resumo") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
                .testTag("onboarding_screen"),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            LinearProgressIndicator(
                progress = { (step + 1) / 8f },
                modifier = Modifier.fillMaxWidth()
            )

            when (step) {
                0 -> {
                    Text("1. Qual cargo ou area voce procura?", style = MaterialTheme.typography.headlineMedium)
                    OutlinedTextField(
                        value = role,
                        onValueChange = { role = it },
                        label = { Text("Ex.: Android Developer, Frontend React, Produto") },
                        modifier = Modifier.fillMaxWidth().testTag("onboarding_role_input")
                    )
                }
                1 -> {
                    Text("2. Qual seu nivel de experiencia?", style = MaterialTheme.typography.headlineMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("A definir", "Junior", "Pleno", "Senior", "Lideranca / Lead").forEach { lvl ->
                            FilterChip(selected = seniority == lvl, onClick = { seniority = lvl }, label = { Text(lvl) })
                        }
                    }
                }
                2 -> {
                    Text("3. Quais tecnologias ou competencias quer usar?", style = MaterialTheme.typography.headlineMedium)
                    OutlinedTextField(
                        value = skills,
                        onValueChange = { skills = it },
                        label = { Text("Ex.: Kotlin, TypeScript, React, SQL (opcional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                3 -> {
                    Text("4. Em qual pais reside e onde pode trabalhar?", style = MaterialTheme.typography.headlineMedium)
                    OutlinedTextField(
                        value = residence,
                        onValueChange = { residence = it },
                        label = { Text("Pais de residencia (ex.: Brasil)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                4 -> {
                    Text("5. Qual modelo de trabalho e contrato prefere?", style = MaterialTheme.typography.headlineMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("100% Remoto", "Remoto LATAM", "Hibrido").forEach { m ->
                            FilterChip(selected = workMode == m, onClick = { workMode = m }, label = { Text(m) })
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Tipo de contrato:", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("CLT / PJ", "Tempo integral", "Contrato internacional", "A definir").forEach { c ->
                            FilterChip(selected = contractType == c, onClick = { contractType = c }, label = { Text(c) })
                        }
                    }
                }
                5 -> {
                    Text("6. Quais idiomas e fuso horario atende?", style = MaterialTheme.typography.headlineMedium)
                    OutlinedTextField(
                        value = languages,
                        onValueChange = { languages = it },
                        label = { Text("Ex.: Portugues, Ingles (opcional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = timezonePref,
                        onValueChange = { timezonePref = it },
                        label = { Text("Fuso horario (ex.: America/Sao_Paulo, UTC-3)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                6 -> {
                    Text("7. Qual faixa salarial procura? (Opcional)", style = MaterialTheme.typography.headlineMedium)
                    OutlinedTextField(
                        value = salaryOpt,
                        onValueChange = { salaryOpt = it },
                        label = { Text("Opcional — pode deixar em branco") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                else -> {
                    Text("Confira seu resumo antes de salvar", style = MaterialTheme.typography.headlineMedium)
                    CareerHubCard {
                        Text("Cargo: ${role.ifBlank { "Nao informado" }}")
                        Text("Nivel: $seniority")
                        Text("Tecnologias: ${skills.ifBlank { "Nao informado" }}")
                        Text("Residencia: ${residence.ifBlank { "Brasil" }}")
                        Text("Modalidade: $workMode • Contrato: $contractType")
                        Text("Idiomas: ${languages.ifBlank { "Nao informado" }}")
                        Text("Fuso: ${timezonePref.ifBlank { "Nao informado" }}")
                        Text("Salario opcional: ${salaryOpt.ifBlank { "Nao informado" }}")
                    }
                    Button(
                        onClick = {
                            onConfirmAndGenerateSearch(
                                initialProfile.copy(
                                    targetRole = role.trim(),
                                    seniority = seniority,
                                    skills = skills.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                    residenceCountry = residence.trim().ifBlank { "Brasil" },
                                    workModes = listOf(workMode),
                                    contractTypes = if (contractType == "A definir") emptyList() else listOf(contractType),
                                    languages = languages.split(",").map { it.trim() }.filter { it.isNotBlank() },
                                    timezonePreference = timezonePref.trim(),
                                    optionalSalaryRange = salaryOpt.trim(),
                                    onboardingCompleted = true
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth().testTag("onboarding_confirm_button")
                    ) {
                        Text("Confirmar e gerar busca")
                    }
                }
            }

            if (step < 7) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { step++ }, modifier = Modifier.testTag("onboarding_skip_button")) {
                        Text("Pular / Editar depois")
                    }
                    Button(onClick = { step++ }, modifier = Modifier.testTag("onboarding_next_button")) {
                        Text(if (step == 6) "Ver resumo" else "Avancar")
                    }
                }
            } else {
                TextButton(onClick = { step = 0 }) { Text("Editar respostas") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    notifications: List<AppNotificationItem>,
    onBack: () -> Unit,
    onMarkRead: (Long) -> Unit,
    onMarkAllRead: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Alertas e notificacoes") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                },
                actions = {
                    if (notifications.any { !it.isRead }) {
                        TextButton(onClick = onMarkAllRead) { Text("Marcar lidas") }
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (notifications.isEmpty()) {
                item {
                    CareerHubCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Notifications, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Nenhum alerta interno ainda. Ative alertas em uma busca salva ou lembrete em uma entrevista.")
                        }
                    }
                }
            } else {
                items(notifications, key = { it.id }) { n ->
                    CareerHubCard(
                        onClick = { onMarkRead(n.id) },
                        containerColor = if (n.isRead) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                    ) {
                        Text(n.title, style = MaterialTheme.typography.titleMedium)
                        Text(n.subtitle, style = MaterialTheme.typography.bodyMedium)
                        Text(formatDateShortPt(n.createdAtMillis), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
