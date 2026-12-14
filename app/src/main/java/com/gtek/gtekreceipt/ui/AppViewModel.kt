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

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as App
    private val repo = app.repo
    private val prefs = app.prefs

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
        return repo.insertReceipt(receipt, items, rawPage)
    }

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
}
