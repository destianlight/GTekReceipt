@file:OptIn(ExperimentalMaterial3Api::class)

package com.gtek.gtekreceipt.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.ai.Provider
import com.gtek.gtekreceipt.data.AiLogRow
import com.gtek.gtekreceipt.util.Br
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Every AI call (newest first): provider, task, result, time, tokens. Tap one for details. */
@Composable
fun AiLogScreen(vm: AppViewModel) {
    var errorsOnly by remember { mutableStateOf(false) }
    var provider by remember { mutableStateOf<String?>(null) }
    var rows by remember { mutableStateOf<List<AiLogRow>>(emptyList()) }
    var open by remember { mutableStateOf<AiLogRow?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val changes by vm.logChanges.collectAsStateWithLifecycle()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    LaunchedEffect(errorsOnly, provider, changes) { rows = vm.aiLog(errorsOnly, provider) }

    fun asText(list: List<AiLogRow>) = list.joinToString("\n") { lineText(it) + (it.error?.let { e -> "\n    $e" } ?: "") }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.ai_log_title)) },
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                },
                actions = {
                    IconButton(onClick = {
                        clipboard.setText(AnnotatedString(asText(rows)))
                        vm.message(UiMessage(R.string.msg_copied))
                    }, enabled = rows.isNotEmpty()) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.action_copy)) }
                    IconButton(onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "GTek-Recibo AI log")
                            putExtra(Intent.EXTRA_TEXT, asText(rows))
                        }
                        context.startActivity(Intent.createChooser(send, context.getString(R.string.action_share)))
                    }, enabled = rows.isNotEmpty()) { Icon(Icons.Rounded.Share, stringResource(R.string.action_share)) }
                    IconButton(onClick = { confirmClear = true }, enabled = rows.isNotEmpty()) {
                        Icon(Icons.Rounded.DeleteSweep, stringResource(R.string.ai_log_clear))
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 12.dp, end = 12.dp,
                top = padding.calculateTopPadding() + 4.dp, bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = !errorsOnly && provider == null, onClick = { errorsOnly = false; provider = null }, label = { Text(stringResource(R.string.filter_all)) })
                    FilterChip(selected = errorsOnly, onClick = { errorsOnly = !errorsOnly }, label = { Text(stringResource(R.string.ai_log_errors)) })
                    Provider.entries.forEach { p ->
                        FilterChip(
                            selected = provider == p.name,
                            onClick = { provider = if (provider == p.name) null else p.name },
                            label = { Text(p.title.substringAfterLast(' ')) },
                        )
                    }
                }
            }
            if (rows.isEmpty()) {
                item { EmptyState(Icons.Rounded.Terminal, stringResource(R.string.ai_log_empty_title), stringResource(R.string.ai_log_empty_body)) }
            }
            items(rows, key = { it.id }) { r ->
                Surface(
                    onClick = { open = r },
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
                        Box(
                            Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(if (r.ok) Brand.Mint else Brand.Danger),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(lineText(r), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            r.error?.let {
                                Text(it, style = MaterialTheme.typography.bodySmall, color = Brand.Danger, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }

    open?.let { r ->
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(providerTitle(r.provider) + " · " + r.task) },
            text = {
                SelectionContainer {
                    Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                        Text(detailText(r), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { clipboard.setText(AnnotatedString(detailText(r))); open = null }) { Text(stringResource(R.string.action_copy)) }
            },
            dismissButton = { TextButton(onClick = { open = null }) { Text(stringResource(R.string.action_back)) } },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.ai_log_clear)) },
            text = { Text(stringResource(R.string.ai_log_clear_body)) },
            confirmButton = {
                TextButton(onClick = { vm.clearAiLog(); confirmClear = false }) {
                    Text(stringResource(R.string.ai_log_clear), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.action_cancel)) } },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        )
    }
}

private val TIME = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss")

private fun providerTitle(name: String) = Provider.entries.firstOrNull { it.name == name }?.title ?: name

/** "14/12 06:01:22 · Google Gemini · categorize 12 itens · ✔ 1,8 s · 1.240 tokens" */
private fun lineText(r: AiLogRow): String = buildString {
    append(TIME.format(Instant.ofEpochMilli(r.at).atZone(ZoneId.systemDefault())))
    append(" · ").append(providerTitle(r.provider))
    append(" · ").append(r.task)
    r.detail?.let { append(" ").append(it) }
    append(" · ").append(if (r.ok) "✔" else "✖")
    append(" ").append(String.format(Br.LOCALE, "%.1f s", r.ms / 1000.0))
    val tokens = (r.tokensIn ?: 0) + (r.tokensOut ?: 0)
    if (tokens > 0) append(" · ").append(java.text.NumberFormat.getIntegerInstance(Br.LOCALE).format(tokens)).append(" tokens")
}

private fun detailText(r: AiLogRow): String = buildString {
    appendLine(lineText(r))
    appendLine("model: ${r.model ?: "—"}")
    appendLine("tokens in/out: ${r.tokensIn ?: "—"} / ${r.tokensOut ?: "—"}")
    r.error?.let { appendLine(); appendLine("error:"); appendLine(it) }
    r.request?.let { appendLine(); appendLine("request:"); appendLine(it) }
    r.response?.let { appendLine(); appendLine("response:"); appendLine(it) }
}.trim()
