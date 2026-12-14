@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.gtek.gtekreceipt.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PostAdd
import androidx.compose.material.icons.rounded.Receipt
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.ai.Categorize
import com.gtek.gtekreceipt.ai.ChatPayload
import com.gtek.gtekreceipt.ai.Display
import com.gtek.gtekreceipt.ai.OpenAction
import com.gtek.gtekreceipt.ai.OpenScreen
import com.gtek.gtekreceipt.data.ChatMessage
import com.gtek.gtekreceipt.data.ConversationSummary
import com.gtek.gtekreceipt.data.ItemKind
import com.gtek.gtekreceipt.data.ItemQuery
import com.gtek.gtekreceipt.data.ReceiptKind
import com.gtek.gtekreceipt.data.ReceiptQuery
import com.gtek.gtekreceipt.util.Br
import com.gtek.gtekreceipt.util.DateFilter
import com.gtek.gtekreceipt.util.DatePreset
import java.time.LocalDate

/** "Talk to your data": questions about the current ledger, answered from the phone's own database. */
@Composable
fun ChatScreen(vm: AppViewModel) {
    val chat by vm.chat.collectAsStateWithLifecycle()
    val step by vm.chatStep.collectAsStateWithLifecycle()
    val home by vm.home.collectAsStateWithLifecycle()
    val categories by vm.categories.collectAsStateWithLifecycle()
    val groups by vm.groups.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var input by remember { mutableStateOf("") }
    var showHistory by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val locale = appLocale()

    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val text = r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) vm.askChat(text)
    }

    fun send() {
        if (input.isBlank()) return
        vm.askChat(input)
        input = ""
    }

    fun open(o: OpenAction) {
        val f = if (o.from != null && o.to != null) {
            try { DateFilter(DatePreset.CUSTOM, LocalDate.parse(o.from), LocalDate.parse(o.to)) } catch (_: Exception) { DateFilter(DatePreset.ALL) }
        } else DateFilter(DatePreset.ALL)
        val name = o.name.orEmpty()
        val fold = Categorize.fold(name)
        val screen: Screen = when (o.screen) {
            OpenScreen.CATEGORY -> categories.firstOrNull { Categorize.fold(it.name) == fold }
                ?.let { Screen.Items(ItemQuery(ItemKind.CATEGORY, it.name, id = it.id), f) }
                ?: Screen.Items(ItemQuery(ItemKind.PRODUCT, name, key = name, like = true), f)
            OpenScreen.GROUP -> groups.firstOrNull { Categorize.fold(it.name) == fold }
                ?.let { Screen.Items(ItemQuery(ItemKind.GROUP, it.name, id = it.id), f) }
                ?: Screen.Items(ItemQuery(ItemKind.NO_GROUP, name), f)
            OpenScreen.STORE -> Screen.ReceiptList(ReceiptQuery(ReceiptKind.STORE, name, value = name, like = true), f)
            OpenScreen.PAYMENT -> Screen.ReceiptList(ReceiptQuery(ReceiptKind.PAYMENT, name, value = name, like = true), f)
            OpenScreen.PRODUCT -> Screen.Items(ItemQuery(ItemKind.PRODUCT, name, key = name, like = true), f)
            OpenScreen.UNCATEGORISED -> Screen.Items(ItemQuery(ItemKind.UNCATEGORISED, context.getString(R.string.no_category)), f)
        }
        vm.go(screen)
    }

    LaunchedEffect(chat.messages.size, step) {
        val n = chat.messages.size + (if (step != null) 1 else 0)
        if (n > 0) listState.animateScrollToItem(n - 1)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(stringResource(R.string.chat_title), style = MaterialTheme.typography.titleMedium)
                        home.current?.let { Text(it.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.action_back)) }
                },
                actions = {
                    IconButton(onClick = { showHistory = true }) { Icon(Icons.Rounded.History, stringResource(R.string.chat_history)) }
                    IconButton(onClick = { vm.newConversation() }, enabled = chat.messages.isNotEmpty() && step == null) {
                        Icon(Icons.Rounded.PostAdd, stringResource(R.string.chat_new))
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding().imePadding()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(stringResource(R.string.chat_placeholder)) },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(6.dp))
                if (input.isBlank()) {
                    IconButton(
                        enabled = step == null,
                        onClick = {
                            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
                                putExtra(RecognizerIntent.EXTRA_PROMPT, context.getString(R.string.chat_placeholder))
                            }
                            try { speech.launch(i) } catch (_: ActivityNotFoundException) { vm.message(UiMessage(R.string.chat_no_speech)) }
                        },
                    ) { Icon(Icons.Rounded.Mic, stringResource(R.string.chat_mic)) }
                } else {
                    IconButton(onClick = { send() }, enabled = step == null) {
                        Icon(Icons.AutoMirrored.Rounded.Send, stringResource(R.string.chat_send), tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
    ) { padding ->
        if (chat.messages.isEmpty() && step == null) {
            EmptyChat(Modifier.padding(padding), onAsk = { vm.askChat(it) })
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(
                start = 12.dp, end = 12.dp,
                top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 12.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(chat.messages, key = { it.id }) { m ->
                if (m.role == "user") UserBubble(m.text)
                else AssistantBubble(m, busy = step != null, onAsk = { vm.askChat(it) }, onOpen = { open(it) }, onReceipts = { ids ->
                    vm.go(Screen.ReceiptList(ReceiptQuery(ReceiptKind.IDS, context.getString(R.string.chat_receipts_title), ids = ids), DateFilter(DatePreset.ALL)))
                }, onAiSettings = { vm.go(Screen.AiSettings) })
            }
            step?.let { s -> item(key = "busy") { BusyBubble(s) } }
        }
    }

    if (showHistory) {
        HistorySheet(vm, current = chat.conversation, onDismiss = { showHistory = false })
    }
}

@Composable
private fun EmptyChat(modifier: Modifier, onAsk: (String) -> Unit) {
    val suggestions = LocalContext.current.resources.getStringArray(R.array.chat_suggestions).toList()
    Column(
        modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.size(72.dp).clip(CircleShape).background(Brand.Yellow.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.AutoAwesome, null, tint = Brand.Yellow, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.chat_empty_title), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.chat_empty_body), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            suggestions.forEach { s -> AssistChip(onClick = { onAsk(s) }, label = { Text(s) }) }
        }
    }
}

@Composable
private fun UserBubble(text: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.widthIn(max = 300.dp)
                .clip(RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun BusyBubble(step: ChatStep) {
    Row(
        Modifier.clip(RoundedCornerShape(20.dp)).background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Brand.Yellow)
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(
                when (step) {
                    ChatStep.THINKING -> R.string.chat_step_thinking
                    ChatStep.QUERYING -> R.string.chat_step_querying
                    ChatStep.WRITING -> R.string.chat_step_writing
                }
            ),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun AssistantBubble(
    m: ChatMessage,
    busy: Boolean,
    onAsk: (String) -> Unit,
    onOpen: (OpenAction) -> Unit,
    onReceipts: (List<Long>) -> Unit,
    onAiSettings: () -> Unit,
) {
    val p = remember(m.payload) { m.payload?.let { runCatching { ChatPayload.fromJson(it) }.getOrNull() } ?: ChatPayload(m.text) }
    val clipboard = LocalClipboardManager.current
    Surface(shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 6.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            if (p.error != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.ErrorOutline, null, tint = Brand.Danger, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            when (p.error) {
                                "no_keys" -> R.string.chat_err_no_keys
                                "ai_failed" -> R.string.chat_err_ai
                                "query" -> R.string.chat_err_query
                                else -> R.string.chat_err_other
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row {
                    if (p.error == "no_keys") TextButton(onClick = onAiSettings) { Text(stringResource(R.string.action_add_key)) }
                    if (p.text.isNotBlank()) {
                        TextButton(onClick = { clipboard.setText(AnnotatedString(p.text)) }) {
                            Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_copy_details))
                        }
                    }
                }
                return@Column
            }

            Text(p.text, style = MaterialTheme.typography.bodyLarge)
            ResultView(p)

            val openAction = p.open
            if (p.display == Display.OPEN && openAction != null) {
                Spacer(Modifier.height(10.dp))
                FilledTonalButton(onClick = { onOpen(openAction) }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.OpenInNew, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(openLabel(openAction), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            val idCol = p.columns.indexOfFirst { it.equals("recibo_id", ignoreCase = true) }
            if (idCol >= 0) {
                val ids = p.rows.mapNotNull { (it.getOrNull(idCol) as? Number)?.toLong() }.distinct()
                if (ids.isNotEmpty()) {
                    TextButton(onClick = { onReceipts(ids) }) {
                        Icon(Icons.Rounded.Receipt, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.chat_see_receipts, ids.size))
                    }
                }
            }
            p.how?.let { how ->
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Top) {
                    Icon(Icons.Rounded.Info, null, Modifier.size(14.dp).padding(top = 2.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.chat_how, how), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (p.truncated) {
                Text(stringResource(R.string.chat_truncated), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (p.suggestions.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    p.suggestions.forEach { s -> AssistChip(onClick = { if (!busy) onAsk(s) }, label = { Text(s) }) }
                }
            }
        }
    }
}

@Composable
private fun openLabel(o: OpenAction): String {
    val name = o.name ?: stringResource(R.string.no_category)
    return stringResource(R.string.chat_open, name)
}

/** Draws the query result the way the AI asked (number, table, bars, line, donut). */
@Composable
private fun ResultView(p: ChatPayload) {
    if (p.rows.isEmpty() || p.columns.isEmpty()) return
    val numericCols = p.columns.indices.filter { c -> p.rows.any { it.getOrNull(c) is Number } && !p.columns[c].equals("recibo_id", true) }
    val valueCol = p.columns.indexOfFirst { it == p.valueColumn }.takeIf { it >= 0 && it in numericCols } ?: numericCols.lastOrNull()
    val labelCol = p.columns.indexOfFirst { it == p.labelColumn }.takeIf { it >= 0 } ?: p.columns.indices.firstOrNull { it !in numericCols }
    val fmt: (Double) -> String = { v -> formatCell(valueCol?.let { p.columns[it] } ?: "", v) }
    Spacer(Modifier.height(10.dp))
    when {
        p.display == Display.NUMBER && valueCol != null -> {
            val v = p.rows.first().getOrNull(valueCol)
            Text(formatCell(p.columns[valueCol], v), style = MaterialTheme.typography.displaySmall.merge(MoneyStyle), color = Brand.Mint)
        }
        p.display in setOf(Display.BARS, Display.LINE, Display.PIE) && valueCol != null && labelCol != null -> {
            val labels = p.rows.map { formatCell(p.columns[labelCol], it.getOrNull(labelCol)) }
            val values = p.rows.map { it.getOrNull(valueCol).asDouble() ?: 0.0 }
            when (p.display) {
                Display.BARS -> MiniBars(labels, values, fmt)
                Display.LINE -> MiniLine(labels, values, fmt)
                else -> MiniDonut(labels, values, fmt, stringResource(R.string.donut_rest))
            }
        }
        p.display == Display.OPEN -> Unit
        else -> ResultTable(p)
    }
}

@Composable
private fun ResultTable(p: ChatPayload) {
    var all by remember { mutableStateOf(false) }
    val cols = p.columns.indices.filter { !p.columns[it].equals("recibo_id", true) }
    val rows = if (all) p.rows else p.rows.take(10)
    Column(Modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            cols.forEach { c ->
                Text(
                    p.columns[c], style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        rows.forEach { r ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                cols.forEach { c ->
                    Text(
                        formatCell(p.columns[c], r.getOrNull(c)), style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (p.rows.size > 10) {
        TextButton(onClick = { all = !all }) {
            Text(stringResource(if (all) R.string.chat_show_less else R.string.chat_show_all, p.rows.size))
        }
    }
}

@Composable
private fun HistorySheet(vm: AppViewModel, current: Long, onDismiss: () -> Unit) {
    var list by remember { mutableStateOf<List<ConversationSummary>?>(null) }
    val changes by vm.chat.collectAsStateWithLifecycle()
    val locale = appLocale()
    LaunchedEffect(changes.messages.size) { list = vm.conversations() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(bottom = 24.dp)) {
            Text(stringResource(R.string.chat_history), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            val l = list
            if (l != null && l.isEmpty()) {
                Text(stringResource(R.string.chat_history_empty), modifier = Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            l?.forEach { c ->
                Row(
                    Modifier.fillMaxWidth().clickable { vm.openConversation(c.id); onDismiss() }.padding(start = 24.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            c.firstQuestion.ifBlank { "…" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (c.id == current) MaterialTheme.colorScheme.primary else Color.Unspecified,
                        )
                        Text(Br.dateTime(c.at, locale), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { vm.deleteConversation(c.id); list = l.filter { it.id != c.id } }) {
                        Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.action_delete))
                    }
                }
            }
        }
    }
}
