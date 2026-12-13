package com.example.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.EligibilityStatus
import com.example.model.Job
import com.example.model.JobFreshnessStatus
import com.example.model.JobMatchEvaluation
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

@Composable
fun CareerHubCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit
) {
    val cardModifier = if (onClick != null) {
        modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    } else {
        modifier.fillMaxWidth()
    }
    Card(
        modifier = cardModifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun FreshnessBadge(status: JobFreshnessStatus) {
    val (bg, fg, icon) = when (status) {
        JobFreshnessStatus.ACTIVE_CONFIRMED -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Filled.CheckCircle
        )
        JobFreshnessStatus.UNCONFIRMED -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Filled.Schedule
        )
        JobFreshnessStatus.CLOSED -> Triple(
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.error,
            Icons.Filled.Warning
        )
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text = status.labelPt,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun EligibilityBadge(status: EligibilityStatus) {
    val (bg, fg) = when (status) {
        EligibilityStatus.CONFIRMED -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        EligibilityStatus.NOT_INFORMED -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
        EligibilityStatus.POSSIBLE_MISMATCH -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
    }
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg
    ) {
        Text(
            text = "Elegibilidade: ${status.labelPt}",
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelMedium,
            color = fg
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JobCard(
    evaluation: JobMatchEvaluation,
    isSaved: Boolean,
    onOpenDetail: () -> Unit,
    onToggleSave: () -> Unit,
    modifier: Modifier = Modifier
) {
    val job = evaluation.job
    CareerHubCard(
        modifier = modifier.testTag("job_card_${job.id}"),
        onClick = onOpenDetail
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = job.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${job.company} • ${job.workMode}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }
            IconButton(
                onClick = onToggleSave,
                modifier = Modifier.testTag("save_job_button_${job.id}")
            ) {
                Icon(
                    imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                    contentDescription = if (isSaved) "Remover vaga salva" else "Salvar vaga",
                    tint = if (isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FreshnessBadge(job.freshnessStatus)
            EligibilityBadge(evaluation.eligibilityStatus)
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "Local aceito: ${job.eligibilityDisplay}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "Salario: ${job.salaryDisplay}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (evaluation.matchReasons.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Por que apareceu: ${evaluation.matchReasons.first()}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        if (job.skills.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                job.skills.take(4).forEach { skill ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = skill,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${job.sourceName} • ${formatDateShortPt(job.publishedAtMillis)}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = onOpenDetail,
                modifier = Modifier.testTag("open_job_button_${job.id}")
            ) {
                Text("Abrir vaga")
            }
        }
    }
}

@Composable
fun AiServiceNoticeBanner(
    text: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.small,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.25f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
fun ExternalSiteConfirmDialog(
    siteLabel: String,
    url: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Abrir site externo") },
        text = {
            Text(
                "Voce esta saindo do CareerHub para abrir '$siteLabel' no navegador:\n\n$url\n\nAo retornar, voce podera decidir manualmente se deseja registrar a candidatura."
            )
        },
        confirmButton = {
            Button(onClick = onConfirm) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Continuar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}

@Composable
fun ReturnFromExternalApplyDialog(
    job: Job,
    onRegisterSent: () -> Unit,
    onSaveOnly: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Registrar candidatura?") },
        text = {
            Text(
                "Voce abriu o link oficial de '${job.title}' (${job.company}). O CareerHub nunca marca envios automaticamente.\n\nDeseja registrar esta vaga no seu pipeline?"
            )
        },
        confirmButton = {
            Button(onClick = onRegisterSent, modifier = Modifier.testTag("confirm_register_sent_button")) {
                Text("Sim, candidatura enviada")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onSaveOnly) {
                    Text("Apenas salvar")
                }
                TextButton(onClick = onDismiss) {
                    Text("Agora nao")
                }
            }
        }
    )
}

fun openExternalBrowser(context: Context, url: String) {
    val clean = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(clean)))
    }
}

fun formatDateShortPt(millis: Long?): String {
    if (millis == null || millis <= 0L) return "Data nao informada"
    val diffDays = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - millis)
    return when {
        diffDays <= 0L -> "Hoje"
        diffDays == 1L -> "Ontem"
        diffDays in 2..7 -> "Ha $diffDays dias"
        else -> SimpleDateFormat("dd/MM/yyyy", Locale("pt", "BR")).format(Date(millis))
    }
}

private enum class AuthDialogMode(val label: String) {
    LOGIN("Entrar"),
    SIGNUP("Criar conta"),
    RESET("Recuperar senha")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AuthModalDialog(
    isSupabaseConfigured: Boolean,
    isLoading: Boolean,
    statusMessage: String?,
    onSignIn: (String, String) -> Unit,
    onSignUp: (String, String) -> Unit,
    onResetPassword: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var mode by remember { mutableStateOf(AuthDialogMode.LOGIN) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Conta CareerHub (Supabase)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Voce pode explorar vagas e empresas sem conta. Para salvar perfil, vagas, candidaturas e curriculos com seguranca, entre na sua conta.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!isSupabaseConfigured) {
                    Text(
                        "Supabase nao configurado neste build (SUPABASE_URL / SUPABASE_ANON_KEY).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AuthDialogMode.entries.forEach { m ->
                        FilterChip(
                            selected = mode == m,
                            onClick = { mode = m },
                            label = { Text(m.label) }
                        )
                    }
                }
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("E-mail") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("auth_email_input")
                )
                if (mode != AuthDialogMode.RESET) {
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Senha (minimo 6 caracteres)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("auth_password_input")
                    )
                }
                if (!statusMessage.isNullOrBlank()) {
                    Text(
                        text = statusMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (isLoading) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Conectando...")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    when (mode) {
                        AuthDialogMode.LOGIN -> onSignIn(email, password)
                        AuthDialogMode.SIGNUP -> onSignUp(email, password)
                        AuthDialogMode.RESET -> onResetPassword(email)
                    }
                },
                enabled = !isLoading && isSupabaseConfigured,
                modifier = Modifier.testTag("auth_submit_button")
            ) {
                Text(mode.label)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Continuar sem conta") }
        }
    )
}

@Composable
fun SyncConflictDialog(
    onPushLocalToCloud: () -> Unit,
    onUseCloudOnly: () -> Unit,
    onCancelAndPreserveLocal: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancelAndPreserveLocal,
        title = { Text("Dados locais encontrados") },
        text = {
            Text(
                "Existem registros salvos localmente neste dispositivo. Para nunca descartar nem mesclar dados silenciosamente, escolha como deseja prosseguir:"
            )
        },
        confirmButton = {
            Button(onClick = onPushLocalToCloud) {
                Text("Enviar dados locais para a conta")
            }
        },
        dismissButton = {
            Column {
                OutlinedButton(onClick = onUseCloudOnly) {
                    Text("Carregar apenas dados da conta")
                }
                TextButton(onClick = onCancelAndPreserveLocal) {
                    Text("Cancelar e manter local (desconectar)")
                }
            }
        }
    )
}
