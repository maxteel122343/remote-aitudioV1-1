package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.data.ai.AiResumeSuggestion
import com.example.model.CandidateProfile
import com.example.model.Job
import com.example.model.ResumeDocumentItem
import com.example.model.ResumeLanguage
import com.example.model.ResumeProcessingState
import com.example.model.ResumeSections
import com.example.model.ResumeVersionItem
import com.example.ui.components.AiServiceNoticeBanner
import com.example.ui.components.CareerHubCard
import com.example.ui.components.openExternalBrowser
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResumeHubScreen(
    documents: List<ResumeDocumentItem>,
    versions: List<ResumeVersionItem>,
    uploadState: ResumeProcessingState,
    uploadMessage: String?,
    lastImportedDocId: Long?,
    onBack: () -> Unit,
    onImportUri: (android.net.Uri) -> Unit,
    onOpenReview: (Long) -> Unit,
    onCreateFromProfile: () -> Unit,
    onOpenEditor: (Long) -> Unit,
    onOpenSignedOriginal: suspend (String) -> Result<String>,
    onDeleteDocument: (ResumeDocumentItem) -> Unit,
    onDeleteVersion: (Long) -> Unit,
    onClearUploadStatus: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var signedUrlError by remember { mutableStateOf<String?>(null) }
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportUri(uri)
    }

    LaunchedEffect(lastImportedDocId, uploadState) {
        if (lastImportedDocId != null && uploadState == ResumeProcessingState.NEEDS_REVIEW) {
            onOpenReview(lastImportedDocId)
            onClearUploadStatus()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Meus curriculos") },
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
                .testTag("resume_hub_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                CareerHubCard {
                    Text("Criar ou importar curriculo", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Envie um arquivo PDF ou DOCX para extrair o texto e revisar, ou monte uma nova versao em pt-BR ou English usando seu perfil confirmado. Seu arquivo original nunca e sobrescrito.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                filePicker.launch(
                                    arrayOf(
                                        "application/pdf",
                                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                                    )
                                )
                            },
                            modifier = Modifier.weight(1f).testTag("upload_resume_button")
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Enviar PDF/DOCX")
                        }
                        OutlinedButton(
                            onClick = onCreateFromProfile,
                            modifier = Modifier.weight(1f).testTag("create_resume_profile_button")
                        ) {
                            Text("Criar com meu perfil")
                        }
                    }

                    if (uploadState == ResumeProcessingState.PROCESSING) {
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator()
                            Text("Processando arquivo...")
                        }
                    } else if (uploadMessage != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(uploadMessage, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        lastImportedDocId?.let { id ->
                            TextButton(onClick = { onOpenReview(id) }) {
                                Text("Abrir revisao / colar texto manualmente")
                            }
                        }
                    }
                }
            }

            item { Text("Versoes editaveis (${versions.size})", style = MaterialTheme.typography.titleMedium) }
            if (versions.isEmpty()) {
                item {
                    CareerHubCard {
                        Text("Nenhuma versao criada ainda. Crie com seu perfil ou importe um arquivo.")
                    }
                }
            } else {
                items(versions, key = { "ver_${it.id}" }) { v ->
                    CareerHubCard(onClick = { onOpenEditor(v.id) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(v.title, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Idioma: ${v.language.labelPt}" +
                                        (v.targetJobTitle?.let { " • Vaga: $it" } ?: ""),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(onClick = { onDeleteVersion(v.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Excluir versao")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onOpenEditor(v.id) }) {
                                Text("Visualizar, editar e baixar PDF/DOCX")
                            }
                        }
                    }
                }
            }

            if (documents.isNotEmpty()) {
                item { Text("Arquivos enviados (${documents.size})", style = MaterialTheme.typography.titleMedium) }
                signedUrlError?.let { err ->
                    item {
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                items(documents, key = { "doc_${it.id}" }) { doc ->
                    CareerHubCard {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(doc.fileName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${doc.format} • ${doc.processingState.labelPt}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteDocument(doc) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Excluir arquivo")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { onOpenReview(doc.id) }) {
                                Text("Revisar texto extraido")
                            }
                            if (doc.storagePath.isNotBlank()) {
                                TextButton(onClick = {
                                    signedUrlError = null
                                    scope.launch {
                                        onOpenSignedOriginal(doc.storagePath).fold(
                                            onSuccess = { url -> openExternalBrowser(context, url) },
                                            onFailure = { e -> signedUrlError = e.localizedMessage ?: "Falha ao gerar URL assinada." }
                                        )
                                    }
                                }) {
                                    Text("Abrir original (link privado)")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResumeReviewScreen(
    document: ResumeDocumentItem?,
    onBack: () -> Unit,
    onConfirmToVersion: (String, ResumeLanguage) -> Unit
) {
    var editableText by remember(document?.id) { mutableStateOf(document?.extractedText.orEmpty()) }
    var language by remember { mutableStateOf(ResumeLanguage.PT_BR) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Revisar arquivo importado") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                CareerHubCard {
                    Text(document?.fileName ?: "Importacao manual", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Estado: ${document?.processingState?.labelPt ?: "Revisao necessaria"}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (!document?.errorDetail.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(document?.errorDetail.orEmpty(), color = MaterialTheme.colorScheme.error)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Aviso: a formatacao visual do arquivo original nao e preservada; revise o texto extraido ou cole o conteudo antes de converter para o editor do CareerHub.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = editableText,
                    onValueChange = { editableText = it },
                    label = { Text("Texto extraido (ou cole seu curriculo aqui)") },
                    modifier = Modifier.fillMaxWidth().testTag("review_extracted_text"),
                    minLines = 10
                )
            }

            item {
                Text("Idioma da nova versao:", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ResumeLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = language == lang,
                            onClick = { language = lang },
                            label = { Text(lang.labelPt) }
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { onConfirmToVersion(editableText, language) },
                    enabled = editableText.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("confirm_extracted_resume_button")
                ) {
                    Text("Confirmar e abrir no editor")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResumeEditorScreen(
    existingVersion: ResumeVersionItem?,
    targetJob: Job?,
    profile: CandidateProfile,
    suggestions: List<AiResumeSuggestion>,
    isSuggestionsLoading: Boolean,
    suggestionsError: String?,
    aiNotice: String,
    onGrantAiConsent: (Boolean) -> Unit,
    onBack: () -> Unit,
    onRequestSuggestions: (ResumeSections, Job?, ResumeLanguage) -> Unit,
    onClearSuggestions: () -> Unit,
    onSaveVersion: (ResumeVersionItem) -> Unit,
    onExportPdfUri: suspend (android.net.Uri, ResumeSections) -> Result<Unit>,
    onExportDocxUri: suspend (android.net.Uri, ResumeSections) -> Result<Unit>,
    onSharePdfFile: suspend (String, ResumeSections) -> Result<java.io.File>,
    onShareDocxFile: suspend (String, ResumeSections) -> Result<java.io.File>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var title by remember(existingVersion?.id) {
        mutableStateOf(
            existingVersion?.title ?: if (targetJob != null) "Curriculo — ${targetJob.title}" else "Curriculo base"
        )
    }
    var language by remember(existingVersion?.id) {
        mutableStateOf(existingVersion?.language ?: ResumeLanguage.PT_BR)
    }
    var sections by remember(existingVersion?.id) {
        mutableStateOf(
            existingVersion?.sections ?: ResumeSections(
                fullName = "Candidato(a) CareerHub",
                headline = profile.targetRole.ifBlank { "Profissional Remoto" },
                contactInfo = "${profile.residenceCountry} • ${profile.portfolioLinks.joinToString(" | ")}",
                summary = profile.experienceSummary,
                skills = profile.skills.joinToString(", "),
                languages = profile.languages.joinToString(", ")
            )
        )
    }
    var previewMode by remember { mutableStateOf(false) }
    var exportStatus by remember { mutableStateOf<String?>(null) }

    val pdfSaver = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = onExportPdfUri(uri, sections)
                exportStatus = if (res.isSuccess) "PDF exportado com sucesso." else "Falha ao exportar PDF."
            }
        }
    }

    val docxSaver = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.wordprocessingml.document")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = onExportDocxUri(uri, sections)
                exportStatus = if (res.isSuccess) "DOCX exportado com sucesso." else "Falha ao exportar DOCX."
            }
        }
    }

    fun buildCurrentVersion(exportFmt: String = existingVersion?.lastExportFormat.orEmpty()): ResumeVersionItem {
        return ResumeVersionItem(
            id = existingVersion?.id ?: 0L,
            sourceDocumentId = existingVersion?.sourceDocumentId,
            title = title.ifBlank { "Curriculo" },
            language = language,
            targetJobId = targetJob?.id ?: existingVersion?.targetJobId,
            targetJobTitle = targetJob?.title ?: existingVersion?.targetJobTitle,
            sections = sections,
            lastExportFormat = exportFmt,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Editor e previa") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar")
                    }
                },
                actions = {
                    TextButton(onClick = { previewMode = !previewMode }) {
                        Text(if (previewMode) "Editar" else "Previa")
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("resume_editor_screen"),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                AiServiceNoticeBanner(text = aiNotice)
            }

            if (previewMode) {
                item {
                    CareerHubCard {
                        Text(sections.fullName.ifBlank { "Nome nao informado" }, style = MaterialTheme.typography.headlineMedium)
                        Text(sections.headline, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        if (sections.contactInfo.isNotBlank()) Text(sections.contactInfo, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(10.dp))
                        listOf(
                            "RESUMO" to sections.summary,
                            "EXPERIENCIA" to sections.experience,
                            "COMPETENCIAS" to sections.skills,
                            "FORMACAO" to sections.education,
                            "IDIOMAS" to sections.languages
                        ).filter { it.second.isNotBlank() }.forEach { (h, b) ->
                            Text(h, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text(b, style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            } else {
                item {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Nome desta versao") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Text("Idioma da versao:", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ResumeLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = language == lang,
                                onClick = { language = lang },
                                label = { Text(lang.labelPt) }
                            )
                        }
                    }
                }

                item {
                    if (!profile.aiConsentGranted) {
                        CareerHubCard {
                            Text("Consentimento para sugestoes de curriculo com IA", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Para enviar seu curriculo em rascunho ao Workers AI e gerar sugestoes de melhoria sem inventar fatos, autorize o processamento contextual.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = { onGrantAiConsent(true) }) {
                                Text("Autorizar sugestoes com IA")
                            }
                        }
                    } else {
                        Button(
                            onClick = { onRequestSuggestions(sections, targetJob, language) },
                            enabled = !isSuggestionsLoading,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (targetJob != null) "Gerar sugestoes de rascunho para ${targetJob.title}"
                                else "Gerar sugestoes de revisao (rascunho)"
                            )
                        }
                    }
                }

                if (isSuggestionsLoading) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator()
                            Text("Gerando sugestoes no Workers AI...")
                        }
                    }
                }

                suggestionsError?.let { err ->
                    item {
                        CareerHubCard(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)) {
                            Text("Falha ao gerar sugestoes", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.error)
                            Text(err, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                items(suggestions) { sug ->
                    CareerHubCard(containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)) {
                        Text("Rascunho sugerido — ${sug.sectionName}", style = MaterialTheme.typography.titleMedium)
                        Text(sug.rationale, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.height(6.dp))
                        Text(sug.suggestedText, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                sections = if ("Competencias" in sug.sectionName) {
                                    sections.copy(skills = sug.suggestedText)
                                } else {
                                    sections.copy(summary = sug.suggestedText)
                                }
                                onClearSuggestions()
                            }) { Text("Aceitar no rascunho") }
                            OutlinedButton(onClick = onClearSuggestions) { Text("Rejeitar") }
                        }
                    }
                }

                item {
                    OutlinedTextField(
                        value = sections.fullName,
                        onValueChange = { sections = sections.copy(fullName = it) },
                        label = { Text("Nome completo") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sections.headline,
                        onValueChange = { sections = sections.copy(headline = it) },
                        label = { Text("Titulo / Cargo") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sections.contactInfo,
                        onValueChange = { sections = sections.copy(contactInfo = it) },
                        label = { Text("Localizacao e links") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sections.summary,
                        onValueChange = { sections = sections.copy(summary = it) },
                        label = { Text("Resumo profissional") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 3
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sections.experience,
                        onValueChange = { sections = sections.copy(experience = it) },
                        label = { Text("Experiencias confirmadas") },
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 4
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sections.skills,
                        onValueChange = { sections = sections.copy(skills = it) },
                        label = { Text("Competencias") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sections.education,
                        onValueChange = { sections = sections.copy(education = it) },
                        label = { Text("Formacao") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = sections.languages,
                        onValueChange = { sections = sections.copy(languages = it) },
                        label = { Text("Idiomas") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            item {
                Button(
                    onClick = {
                        onSaveVersion(buildCurrentVersion())
                        exportStatus = "Versao salva em Meus curriculos."
                    },
                    modifier = Modifier.fillMaxWidth().testTag("save_resume_version_button")
                ) {
                    Text("Salvar versao no CareerHub")
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { pdfSaver.launch("${title.replace(" ", "_")}.pdf") },
                        modifier = Modifier.weight(1f).testTag("export_pdf_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Baixar PDF")
                    }
                    OutlinedButton(
                        onClick = { docxSaver.launch("${title.replace(" ", "_")}.docx") },
                        modifier = Modifier.weight(1f).testTag("export_docx_button")
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Baixar DOCX")
                    }
                }
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = {
                        scope.launch {
                            val fileRes = onSharePdfFile("curriculo_${language.code}", sections)
                            fileRes.onSuccess { file ->
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "application/pdf"
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(share, "Compartilhar PDF"))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Compartilhar previa em PDF")
                }
                exportStatus?.let {
                    Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}
