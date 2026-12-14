package com.gtek.gtekreceipt.data

/** A separate book of receipts (Livro). Receipts never move between ledgers. */
data class Ledger(
    val id: Long,
    val name: String,
    val color: Int,
    val createdAt: Long,
    val receiptCount: Int = 0,
    val totalCents: Long = 0,
)

/** Where a receipt came from. Stored by name, so never rename these. */
enum class ReceiptSource { NFCE_QR, AI_SCAN, MANUAL }

/**
 * How much we trust the numbers.
 * VERIFIED: official NFC-e page and the items add up to the total.
 * CHECKED: read by AI and the items add up to the total it read (later).
 * UNVERIFIED: anything else.
 */
enum class TrustStatus { VERIFIED, CHECKED, UNVERIFIED }

/**
 * A receipt. Almost everything is optional so that it "works with anything":
 * a receipt with just one line item and no store is valid.
 */
data class Receipt(
    val id: Long = 0,
    val ledgerId: Long,
    /** Per-ledger number, shown as GT-000123. */
    val seq: Long = 0,
    val source: ReceiptSource,
    val status: TrustStatus,
    val storeName: String? = null,
    val cnpj: String? = null,
    val address: String? = null,
    /** Purchase time (epoch ms). When unknown, this is the capture time and [dateEstimated] is true. */
    val issuedAt: Long,
    val dateEstimated: Boolean = false,
    val capturedAt: Long,
    val subtotalCents: Long? = null,
    val discountCents: Long? = null,
    val totalCents: Long? = null,
    val taxesCents: Long? = null,
    val itemsCount: Int = 0,
    val paymentMethod: String? = null,
    val paidCents: Long? = null,
    val accessKey: String? = null,
    val noteNumber: String? = null,
    val series: String? = null,
    val protocol: String? = null,
    val state: String? = null,
    val qrText: String? = null,
    val notes: String? = null,
) {
    val displayId get() = "GT-" + seq.toString().padStart(6, '0')
}

data class ReceiptItem(
    val id: Long = 0,
    val receiptId: Long = 0,
    val position: Int,
    val name: String?,
    val code: String? = null,
    val quantity: Double? = null,
    val unit: String? = null,
    val unitPrice: Double? = null,
    val totalCents: Long? = null,
    /** Null = not categorised yet. */
    val categoryId: Long? = null,
)

/** A spending category (shared by all ledgers, names in Portuguese). */
data class Category(
    val id: Long,
    val name: String,
    val color: Int,
    val itemCount: Int = 0,
    val totalCents: Long = 0,
    val groupId: Long? = null,
    /** True when the user chose the group: the AI never moves it. */
    val groupLocked: Boolean = false,
)

/** A group of categories (e.g. Alimentação → Carnes, Hortifruti…). Shared by all ledgers. */
data class CategoryGroup(
    val id: Long,
    val name: String,
    val color: Int,
)

data class Summary(val count: Int, val totalCents: Long)

// ---------- Drill-down lists ----------

enum class ItemKind { CATEGORY, GROUP, NO_GROUP, UNCATEGORISED, PRODUCT }

/**
 * Which items an items list shows. [id] = category or group id. [key] = product key
 * (exact, or a part of the name when [like] is true, e.g. "FRANGO").
 */
data class ItemQuery(
    val kind: ItemKind,
    val title: String,
    val id: Long? = null,
    val key: String? = null,
    val like: Boolean = false,
)

enum class ReceiptKind { STORE, PAYMENT, IDS }

/**
 * Which receipts a receipts list shows. STORE: by [cnpj] when known, else by store [value] (both null = unknown store).
 * PAYMENT: by method [value] (null = not stated). IDS: exactly [ids].
 */
data class ReceiptQuery(
    val kind: ReceiptKind,
    val title: String,
    val value: String? = null,
    val cnpj: String? = null,
    val ids: List<Long> = emptyList(),
    /** Match [value] as a part of the name (from the chat), not exactly. */
    val like: Boolean = false,
)

/** An item with the receipt facts a list needs. */
data class ItemRow(val item: ReceiptItem, val receiptId: Long, val issuedAt: Long, val storeName: String?)

// ---------- Chat ----------

data class ChatMessage(
    val id: Long,
    val conversation: Long,
    val at: Long,
    /** "user" or "assistant" */
    val role: String,
    val text: String,
    /** ChatPayload JSON for assistant messages. */
    val payload: String?,
)

data class ConversationSummary(val id: Long, val firstQuestion: String, val at: Long, val messages: Int)

// ---------- AI log ----------

data class AiLogRow(
    val id: Long,
    val at: Long,
    val provider: String,
    val model: String?,
    val task: String,
    val detail: String?,
    val ok: Boolean,
    val ms: Long,
    val tokensIn: Int?,
    val tokensOut: Int?,
    val error: String?,
    val request: String?,
    val response: String?,
)

data class ProviderStats(
    val today: Int = 0,
    val month: Int = 0,
    val total: Int = 0,
    val okMonth: Int = 0,
    val failMonth: Int = 0,
    val tokensMonth: Long = 0,
    val lastAt: Long? = null,
    val lastModel: String? = null,
    val lastErrorAt: Long? = null,
    val lastError: String? = null,
)
