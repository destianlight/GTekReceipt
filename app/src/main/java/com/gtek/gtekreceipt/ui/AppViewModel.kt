package com.gtek.gtekreceipt.ui

import android.app.Application
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gtek.gtekreceipt.App
import com.gtek.gtekreceipt.R
import com.gtek.gtekreceipt.data.Ledger
import com.gtek.gtekreceipt.data.ChatMessage
import com.gtek.gtekreceipt.data.ConversationSummary
import com.gtek.gtekreceipt.data.ItemQuery
import com.gtek.gtekreceipt.data.ItemRow
import com.gtek.gtekreceipt.data.ReceiptQuery
import com.gtek.gtekreceipt.data.AiLogRow
import com.gtek.gtekreceipt.data.ProviderStats
import com.gtek.gtekreceipt.ai.AllProvidersFailed
import com.gtek.gtekreceipt.ai.ChatPayload
import com.gtek.gtekreceipt.ai.ChatPrompts
import com.gtek.gtekreceipt.ai.ChatTurn
import com.gtek.gtekreceipt.ai.SqlGuard
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.gtek.gtekreceipt.data.Receipt
import com.gtek.gtekreceipt.data.ReceiptItem
import com.gtek.gtekreceipt.data.ReceiptSource
import com.gtek.gtekreceipt.data.Summary
import com.gtek.gtekreceipt.data.TrustStatus
import com.gtek.gtekreceipt.nfce.Images
import com.gtek.gtekreceipt.nfce.ParsedReceipt
import com.gtek.gtekreceipt.nfce.QrCheck
import com.gtek.gtekreceipt.nfce.QrFinder
import com.gtek.gtekreceipt.nfce.StepError
import com.gtek.gtekreceipt.util.DateFilter
import com.gtek.gtekreceipt.util.Br
import com.gtek.gtekreceipt.export.Export
import com.gtek.gtekreceipt.export.ExportData
import com.gtek.gtekreceipt.export.ExportLabels
import com.gtek.gtekreceipt.report.Report
import com.gtek.gtekreceipt.report.ReportBuilder
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Screens. The app keeps a simple back stack of these. */
sealed interface Screen {
    data object Home : Screen
    data object Scanner : Screen
    data class Reading(val qrText: String) : Screen
    data class Detail(val receiptId: Long, val justSaved: Boolean = false) : Screen
    data object Reports : Screen
    data object Categories : Screen
    data object AiSettings : Screen
    data object AiLog : Screen
    data object Chat : Screen
    /** Items list (category, group, product, uncategorised) for a period. */
    data class Items(val query: ItemQuery, val filter: DateFilter) : Screen
    /** Receipts list (store, payment, or a set of receipts) for a period. */
    data class ReceiptList(val query: ReceiptQuery, val filter: DateFilter) : Screen
    data object Ledgers : Screen
    data object Settings : Screen
}

/** A short message for the snackbar. [details] adds a "Copy details" action. */
data class UiMessage(@StringRes val text: Int, val arg: String? = null, val details: String? = null)

data class HomeState(
    val loaded: Boolean = false,
    val ledgers: List<Ledger> = emptyList(),
    val current: Ledger? = null,
    val filter: DateFilter = DateFilter(),
    val receipts: List<Receipt> = emptyList(),
    val summary: Summary = Summary(0, 0),
)

data class ReportState(
    val loaded: Boolean = false,
    val ledger: Ledger? = null,
    val filter: DateFilter = DateFilter(),
    val report: Report? = null,
)

/** What the chat is doing while it answers. */
enum class ChatStep { THINKING, QUERYING, WRITING }

data class ChatState(
    val ledgerId: Long? = null,
    val conversation: Long = 1,
    val messages: List<ChatMessage> = emptyList(),
)

enum class ExportFormat(val ext: String, val mime: String) {
    XLSX("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    CSV("csv", "text/csv"),
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as App
    private val repo = app.repo
    private val prefs = app.prefs
    val aiPrefs = app.aiPrefs
    private val categoryJob = app.categoryJob

    /** A provider chain that writes to the AI log. */
    fun newChain() = app.newChain()

    /** Ticks whenever the database changes. */
    val changes = repo.changes

    /** What the AI categoriser is doing. */
    val categoryStatus = categoryJob.status

    /** Runs the categoriser in the background (does nothing if it's already running). */
    fun categorise() {
        viewModelScope.launch {
            try {
                categoryJob.run()
            } catch (t: Throwable) {
                message(UiMessage(R.string.msg_categorise_failed, details = StepError("Categorise", t).full()))
            }
        }
    }

    val backStack = mutableStateListOf<Screen>(Screen.Home)
    val screen: Screen get() = backStack.last()

    private val currentId = MutableStateFlow(prefs.currentLedgerId)
    private val filter = MutableStateFlow(DateFilter())

    private val _messages = MutableSharedFlow<UiMessage>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    /** True while looking for a QR code in a gallery image. */
    val findingQr = MutableStateFlow(false)

    val home: StateFlow<HomeState> = combine(repo.changes, currentId, filter) { _, id, f -> id to f }
        .mapLatest { (id, f) ->
            val ledgers = repo.ledgers()
            val current = ledgers.firstOrNull { it.id == id } ?: ledgers.firstOrNull()
            if (current != null && current.id != id) setCurrentSilently(current.id)
            val (from, to) = f.epochRange()
            HomeState(
                loaded = true,
                ledgers = ledgers,
                current = current,
                filter = f,
                receipts = if (current != null) repo.receipts(current.id, from, to) else emptyList(),
                summary = if (current != null) repo.summary(current.id, from, to) else Summary(0, 0),
            )
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, HomeState())

    private val reportFilter = MutableStateFlow(DateFilter())

    val report: StateFlow<ReportState> = combine(repo.changes, currentId, reportFilter) { _, id, f -> id to f }
        .mapLatest { (id, f) ->
            val ledger = repo.ledgers().let { all -> all.firstOrNull { it.id == id } ?: all.firstOrNull() }
                ?: return@mapLatest ReportState(loaded = true, filter = f)
            val (from, to) = f.epochRange()
            val receipts = repo.receipts(ledger.id, from, to)
            val items = repo.itemsInRange(ledger.id, from, to)
            val cats = repo.categories()
            val groupNames = repo.groups().associate { it.id to it.name }
            val names = cats.associate { it.id to it.name }
            val groupOf = cats.mapNotNull { c -> c.groupId?.let { g -> groupNames[g]?.let { c.id to it } } }.toMap()
            ReportState(true, ledger, f, withContext(Dispatchers.Default) {
                ReportBuilder.build(receipts, items, f.days(), categoryNames = names, groupOfCategory = groupOf)
            })
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReportState())

    fun setReportFilter(f: DateFilter) {
        reportFilter.value = f
    }

    /**
     * Writes the current ledger's receipts for [filter] to a file in the app's cache (exports/).
     * [labels] and [periodLabel] come from the screen so they are in the app's language.
     */
    suspend fun export(format: ExportFormat, filter: DateFilter, labels: ExportLabels, periodLabel: String): File {
        val ledger = report.value.ledger ?: home.value.current ?: throw IllegalStateException("No ledger")
        val (from, to) = filter.epochRange()
        val receipts = repo.receipts(ledger.id, from, to).sortedBy { it.issuedAt }
        val items = repo.itemsInRange(ledger.id, from, to).groupBy { it.receiptId }
        val cats = repo.categories()
        val names = cats.associate { it.id to it.name }
        val groupNames = repo.groups().associate { it.id to it.name }
        val groupOf = cats.mapNotNull { c -> c.groupId?.let { g -> groupNames[g]?.let { c.id to it } } }.toMap()
        return withContext(Dispatchers.IO) {
            val dir = File(app.cacheDir, "exports").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, exportFileName(ledger.name, filter, format))
            val data = ExportData(ledger.name, periodLabel, receipts, items, categoryNames = names, groupOfCategory = groupOf)
            file.outputStream().buffered().use { out ->
                when (format) {
                    ExportFormat.XLSX -> Export.xlsx(out, data, labels)
                    ExportFormat.CSV -> Export.csv(out, data, labels)
                }
            }
            file
        }
    }

    /** Copies an exported file to where the user chose to save it. */
    fun saveExport(file: File, target: Uri) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) {
                app.contentResolver.openOutputStream(target)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    ?: throw java.io.IOException("Could not open the chosen file for writing")
            }
            message(UiMessage(R.string.msg_saved))
        } catch (t: Throwable) {
            message(UiMessage(R.string.msg_export_failed, details = StepError("Save export", t).full()))
        }
    }

    /** e.g. "GTek-Recibo Casa 2026-12-01 a 2026-12-31.xlsx" (letters, digits, spaces, . _ - only). */
    private fun exportFileName(ledger: String, f: DateFilter, format: ExportFormat): String {
        val safe = ledger.filter { it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_' }.trim().ifEmpty { "Ledger" }
        val days = f.days()
        val period = if (days == null) java.time.LocalDate.now(Br.ZONE).toString()
        else if (days.first == days.second) days.first.toString()
        else "${days.first}_${days.second}"
        return "GTek-Recibo $safe $period.${format.ext}"
    }

    // ---------- navigation ----------

    fun go(s: Screen) {
        backStack += s
    }

    /** Replaces the current screen (e.g. Scanner → Reading, so Back skips the scanner). */
    fun replace(s: Screen) {
        backStack[backStack.lastIndex] = s
    }

    fun back(): Boolean {
        if (backStack.size <= 1) return false
        backStack.removeAt(backStack.lastIndex)
        return true
    }

    fun message(m: UiMessage) {
        _messages.tryEmit(m)
    }

    // ---------- ledgers ----------

    private fun setCurrentSilently(id: Long) {
        prefs.currentLedgerId = id
    }

    fun selectLedger(id: Long) {
        prefs.currentLedgerId = id
        currentId.value = id
        chatConversation.value = null
    }

    fun createLedger(name: String, color: Int) = viewModelScope.launch {
        val id = repo.createLedger(name, color)
        selectLedger(id)
    }

    fun updateLedger(id: Long, name: String, color: Int) = viewModelScope.launch {
        repo.updateLedger(id, name, color)
    }

    fun deleteLedger(id: Long) = viewModelScope.launch {
        repo.deleteLedger(id)
        message(UiMessage(R.string.msg_ledger_deleted))
    }

    // ---------- receipts ----------

    fun setFilter(f: DateFilter) {
        filter.value = f
    }

    suspend fun receipt(id: Long): Receipt? = repo.receipt(id)
    suspend fun items(id: Long): List<ReceiptItem> = repo.items(id)
    suspend fun findByAccessKey(key: String) = repo.findByAccessKey(key)
    suspend fun ledgerName(id: Long): String? = repo.ledgers().firstOrNull { it.id == id }?.name

    fun deleteReceipt(id: Long) = viewModelScope.launch {
        repo.deleteReceipt(id)
        back()
        message(UiMessage(R.string.msg_receipt_deleted))
    }

    /** Saves a receipt read from the SEFAZ page into the current ledger. Returns the new id. */
    suspend fun saveNfce(qr: QrCheck, parsed: ParsedReceipt, rawPage: String): Long {
        val ledger = home.value.current ?: throw IllegalStateException("No ledger selected")
        val now = System.currentTimeMillis()
        val issued = parsed.issuedAt?.toInstant()?.toEpochMilli()
        val receipt = Receipt(
            ledgerId = ledger.id,
            source = ReceiptSource.NFCE_QR,
            status = if (parsed.sumMatches) TrustStatus.VERIFIED else TrustStatus.UNVERIFIED,
            storeName = parsed.storeName,
            cnpj = parsed.cnpj,
            address = parsed.address,
            issuedAt = issued ?: now,
            dateEstimated = issued == null,
            capturedAt = now,
            subtotalCents = parsed.subtotalCents,
            discountCents = parsed.discountCents,
            totalCents = parsed.totalCents ?: parsed.items.takeIf { it.isNotEmpty() }?.let { parsed.itemsSumCents },
            taxesCents = parsed.taxesCents,
            paymentMethod = parsed.paymentMethod,
            paidCents = parsed.paidCents,
            accessKey = parsed.accessKey ?: qr.accessKey,
            noteNumber = parsed.number,
            series = parsed.series,
            protocol = parsed.protocol,
            state = qr.state,
            qrText = qr.raw,
        )
        val items = parsed.items.mapIndexed { i, it ->
            ReceiptItem(
                position = i + 1, name = it.name.ifEmpty { null }, code = it.code, quantity = it.quantity,
                unit = it.unit, unitPrice = it.unitPrice, totalCents = it.totalCents,
            )
        }
        val id = repo.insertReceipt(receipt, items, rawPage)
        categorise()
        return id
    }

    // ---------- categories ----------

    val categories: StateFlow<List<com.gtek.gtekreceipt.data.Category>> = repo.changes
        .mapLatest { repo.categories() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val groups: StateFlow<List<com.gtek.gtekreceipt.data.CategoryGroup>> = repo.changes
        .mapLatest { repo.groups() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The user puts a category in a group (null = no group): the AI won't move it after that. */
    fun setCategoryGroup(categoryId: Long, groupId: Long?) = viewModelScope.launch {
        repo.setCategoryGroup(categoryId, groupId, fromUser = true)
        if (groupId == null) categorise()
    }

    fun addGroup(name: String) = viewModelScope.launch { repo.findOrCreateGroup(name, create = true) }

    fun updateGroup(id: Long, name: String, color: Int) = viewModelScope.launch {
        if (!repo.updateGroup(id, name, color)) message(UiMessage(R.string.msg_group_exists, name))
    }

    /** Deletes a group; the AI regroups its categories. */
    fun deleteGroup(id: Long) = viewModelScope.launch {
        repo.deleteGroup(id)
        categorise()
    }

    /** Adds a category; returns its id (an existing one when the name is already taken). */
    suspend fun addCategory(name: String): Long? = repo.findOrCreateCategory(name, create = true).also { categorise() }

    fun updateCategory(id: Long, name: String, color: Int) = viewModelScope.launch {
        if (!repo.updateCategory(id, name, color)) message(UiMessage(R.string.msg_category_exists, name))
    }

    fun deleteCategory(id: Long) = viewModelScope.launch {
        repo.deleteCategory(id)
        categoryJob.refreshCount()
        categorise()
    }

    /** The user's choice for one item: becomes the rule for that product. */
    suspend fun setItemCategory(itemId: Long, categoryId: Long) {
        repo.setItemCategory(itemId, categoryId)
        categoryJob.refreshCount()
    }

    fun refreshCategoryCount() = viewModelScope.launch { categoryJob.refreshCount() }

    // ---------- gallery ----------

    fun scanImage(uri: Uri) {
        if (findingQr.value) return
        findingQr.value = true
        viewModelScope.launch {
            try {
                val image = withContext(Dispatchers.IO) { Images.load(app.contentResolver, uri) }
                val search = QrFinder.find(image.bitmap)
                image.bitmap.recycle()
                val found = search.found
                if (found != null) {
                    if (screen is Screen.Scanner) replace(Screen.Reading(found.text)) else go(Screen.Reading(found.text))
                } else {
                    message(UiMessage(R.string.msg_no_qr_in_image, details = search.attempts.joinToString("\n")))
                }
            } catch (t: Throwable) {
                message(UiMessage(R.string.msg_image_error, details = StepError("Open image", t).full()))
            } finally {
                findingQr.value = false
            }
        }
    }

    // ---------- drill-down lists ----------

    suspend fun itemRows(q: ItemQuery, f: DateFilter): List<ItemRow> {
        val ledger = home.value.current ?: return emptyList()
        val (from, to) = f.epochRange()
        return repo.itemRows(ledger.id, from, to, q)
    }

    suspend fun receiptsWhere(q: ReceiptQuery, f: DateFilter): List<Receipt> {
        val ledger = home.value.current ?: return emptyList()
        val (from, to) = f.epochRange()
        return repo.receiptsWhere(ledger.id, from, to, q)
    }

    // ---------- AI log and counters ----------

    val aiStats: StateFlow<Map<String, ProviderStats>> = repo.logChanges
        .mapLatest {
            val zone = java.time.ZoneId.systemDefault()
            val today = java.time.LocalDate.now(zone)
            repo.providerStats(
                today.atStartOfDay(zone).toInstant().toEpochMilli(),
                today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** AI errors in the last 24 hours (red dot in Settings). */
    val recentAiErrors: StateFlow<Int> = repo.logChanges
        .mapLatest { repo.errorsSince(System.currentTimeMillis() - 24L * 3600 * 1000) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    val logChanges = repo.logChanges

    suspend fun aiLog(errorsOnly: Boolean, provider: String?): List<AiLogRow> = repo.aiLog(errorsOnly, provider)

    fun clearAiLog() = viewModelScope.launch { repo.clearAiLog() }

    // ---------- chat ----------

    /** Null while idle. */
    val chatStep = MutableStateFlow<ChatStep?>(null)

    /** Null = the ledger's latest conversation. */
    private val chatConversation = MutableStateFlow<Long?>(null)

    val chat: StateFlow<ChatState> = combine(
        repo.chatChanges,
        home.map { it.current?.id }.distinctUntilChanged(),
        chatConversation,
    ) { _, ledgerId, conv -> ledgerId to conv }
        .mapLatest { (ledgerId, conv) ->
            if (ledgerId == null) return@mapLatest ChatState()
            val c = conv ?: repo.latestConversation(ledgerId)
            ChatState(ledgerId, c, repo.chatMessages(ledgerId, c))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatState())

    suspend fun conversations(): List<ConversationSummary> =
        home.value.current?.let { repo.conversations(it.id) } ?: emptyList()

    /** Starts a new conversation (unless the current one is still empty). */
    fun newConversation() = viewModelScope.launch {
        val st = chat.value
        val ledgerId = st.ledgerId ?: return@launch
        if (st.messages.isEmpty()) return@launch
        chatConversation.value = repo.latestConversation(ledgerId) + 1
    }

    fun openConversation(id: Long) {
        chatConversation.value = id
    }

    fun deleteConversation(id: Long) = viewModelScope.launch {
        val ledgerId = chat.value.ledgerId ?: return@launch
        repo.deleteConversation(ledgerId, id)
        chatConversation.value = null
    }

    /** Asks the chat: plan (SQL) → run on the phone → words. Every step goes down the provider chain. */
    fun askChat(question: String) {
        val q = question.trim()
        if (q.isEmpty() || chatStep.value != null) return
        val st = chat.value
        val ledgerId = st.ledgerId ?: home.value.current?.id ?: return
        val conv = st.conversation
        chatStep.value = ChatStep.THINKING
        viewModelScope.launch {
            try {
                val earlier = repo.chatMessages(ledgerId, conv)
                repo.addChatMessage(ledgerId, conv, "user", q, null)
                chatConversation.value = conv
                val history = earlier.zipWithNext()
                    .filter { (a, b) -> a.role == "user" && b.role == "assistant" }
                    .map { (a, b) -> ChatTurn(a.text, b.text) }
                val payload = try {
                    withContext(Dispatchers.IO) { answerChat(ledgerId, q, history) }
                } catch (e: AllProvidersFailed) {
                    ChatPayload(e.message ?: "", error = if (e.noKeys) "no_keys" else "ai_failed")
                } catch (e: Exception) {
                    ChatPayload(StepError("Chat", e).full(), error = "failed")
                }
                repo.addChatMessage(ledgerId, conv, "assistant", payload.text, payload.toJson())
            } finally {
                chatStep.value = null
            }
        }
    }

    private suspend fun answerChat(ledgerId: Long, q: String, history: List<ChatTurn>): ChatPayload {
        val chain = app.newChain()
        val cats = repo.categories()
        val groups = repo.groups()
        val byGroup = LinkedHashMap<String, List<String>>()
        groups.forEach { g -> byGroup[g.name] = cats.filter { it.groupId == g.id }.map { it.name } }
        cats.filter { c -> c.groupId == null || groups.none { it.id == c.groupId } }.map { it.name }
            .takeIf { it.isNotEmpty() }?.let { byGroup["(sem grupo)"] = it }
        val today = java.time.LocalDate.now(Br.ZONE).toString()

        var plan = chain.ask("chat", "plano", ChatPrompts.SYSTEM_PLAN, ChatPrompts.planMessage(q, today, byGroup, history)) {
            ChatPrompts.parsePlan(it)
        }.value
        val firstSql = plan.sql ?: return ChatPayload(plan.direct.orEmpty())

        chatStep.value = ChatStep.QUERYING
        val result = try {
            repo.runChatQuery(ledgerId, SqlGuard.check(firstSql))
        } catch (e: Exception) {
            // One chance to fix the query.
            chatStep.value = ChatStep.THINKING
            plan = chain.ask(
                "chat", "corrigir", ChatPrompts.SYSTEM_PLAN,
                ChatPrompts.planMessage(q, today, byGroup, history, firstSql, e.message ?: e.javaClass.simpleName),
            ) { ChatPrompts.parsePlan(it) }.value
            val fixedSql = plan.sql ?: return ChatPayload(plan.direct.orEmpty())
            chatStep.value = ChatStep.QUERYING
            try {
                repo.runChatQuery(ledgerId, SqlGuard.check(fixedSql))
            } catch (e2: Exception) {
                return ChatPayload("SQL: $fixedSql\n\n${e2.message}", how = plan.how, error = "query")
            }
        }
        val truncated = result.rows.size > SqlGuard.MAX_ROWS
        val rows = result.rows.take(SqlGuard.MAX_ROWS)

        chatStep.value = ChatStep.WRITING
        val words = chain.ask(
            "chat", "resposta", ChatPrompts.SYSTEM_WORDS,
            ChatPrompts.wordsMessage(q, plan, result.copy(rows = rows), history),
        ) { ChatPrompts.parseWords(it) }.value
        return ChatPayload(
            text = words.text, display = plan.display, columns = result.columns, rows = rows,
            labelColumn = plan.labelColumn, valueColumn = plan.valueColumn, open = plan.open, how = plan.how,
            suggestions = words.suggestions, truncated = truncated,
        )
    }

    init {
        viewModelScope.launch { repo.pruneAiLog() }
        categoryJob.onInvalidKey = { p -> message(UiMessage(R.string.msg_ai_invalid_key, p.title)) }
        // Sort anything left uncategorised from earlier (e.g. no internet last time).
        categorise()
    }
}
