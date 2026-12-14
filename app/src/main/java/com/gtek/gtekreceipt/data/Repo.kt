package com.gtek.gtekreceipt.data

import android.content.ContentValues
import android.database.Cursor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** All reads and writes of the local database. Screens re-query when [changes] ticks. */
class Repo(private val db: Db) {

    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes

    private fun changed() {
        _changes.value = _changes.value + 1
    }

    // ---------- Ledgers ----------

    suspend fun ledgers(): List<Ledger> = io {
        db.readableDatabase.rawQuery(
            """
            SELECT l.id, l.name, l.color, l.created_at,
                   COUNT(r.id), COALESCE(SUM(r.total_cents), 0)
            FROM ledgers l LEFT JOIN receipts r ON r.ledger_id = l.id
            GROUP BY l.id ORDER BY l.created_at
            """.trimIndent(), null
        ).use { c ->
            c.map { Ledger(it.getLong(0), it.getString(1), it.getInt(2), it.getLong(3), it.getInt(4), it.getLong(5)) }
        }
    }

    suspend fun createLedger(name: String, color: Int): Long = io {
        val id = db.writableDatabase.insertOrThrow("ledgers", null, ContentValues().apply {
            put("name", name.trim())
            put("color", color)
            put("created_at", System.currentTimeMillis())
            put("next_seq", 1)
        })
        changed()
        id
    }

    suspend fun updateLedger(id: Long, name: String, color: Int) = io {
        db.writableDatabase.update("ledgers", ContentValues().apply {
            put("name", name.trim())
            put("color", color)
        }, "id = ?", arrayOf(id.toString()))
        changed()
    }

    /** Deletes the ledger and every receipt and item in it. */
    suspend fun deleteLedger(id: Long) = io {
        db.writableDatabase.delete("ledgers", "id = ?", arrayOf(id.toString()))
        changed()
    }

    // ---------- Receipts ----------

    /** Receipts in a ledger, newest first. [from] inclusive, [to] exclusive (epoch ms); null = open. */
    suspend fun receipts(ledgerId: Long, from: Long?, to: Long?): List<Receipt> = io {
        val (where, args) = rangeWhere(ledgerId, from, to)
        db.readableDatabase.rawQuery(
            "SELECT $RECEIPT_COLS FROM receipts WHERE $where ORDER BY issued_at DESC, id DESC", args
        ).use { c -> c.map { it.toReceipt() } }
    }

    suspend fun summary(ledgerId: Long, from: Long?, to: Long?): Summary = io {
        val (where, args) = rangeWhere(ledgerId, from, to)
        db.readableDatabase.rawQuery(
            "SELECT COUNT(*), COALESCE(SUM(total_cents), 0) FROM receipts WHERE $where", args
        ).use { c -> if (c.moveToFirst()) Summary(c.getInt(0), c.getLong(1)) else Summary(0, 0) }
    }

    suspend fun receipt(id: Long): Receipt? = io {
        db.readableDatabase.rawQuery("SELECT $RECEIPT_COLS FROM receipts WHERE id = ?", arrayOf(id.toString()))
            .use { c -> if (c.moveToFirst()) c.toReceipt() else null }
    }

    suspend fun items(receiptId: Long): List<ReceiptItem> = io {
        db.readableDatabase.rawQuery(
            "SELECT id, receipt_id, position, name, code, quantity, unit, unit_price, total_cents " +
                "FROM receipt_items WHERE receipt_id = ? ORDER BY position",
            arrayOf(receiptId.toString())
        ).use { c ->
            c.map {
                ReceiptItem(
                    id = it.getLong(0), receiptId = it.getLong(1), position = it.getInt(2),
                    name = it.str(3), code = it.str(4), quantity = it.dbl(5), unit = it.str(6),
                    unitPrice = it.dbl(7), totalCents = it.lng(8),
                )
            }
        }
    }

    /** All items of the receipts in a ledger and date range (same range rules as [receipts]). */
    suspend fun itemsInRange(ledgerId: Long, from: Long?, to: Long?): List<ReceiptItem> = io {
        val (where, args) = rangeWhere(ledgerId, from, to)
        val w = where.replace("ledger_id", "r.ledger_id").replace("issued_at", "r.issued_at")
        db.readableDatabase.rawQuery(
            "SELECT i.id, i.receipt_id, i.position, i.name, i.code, i.quantity, i.unit, i.unit_price, i.total_cents " +
                "FROM receipt_items i JOIN receipts r ON r.id = i.receipt_id WHERE $w ORDER BY i.receipt_id, i.position",
            args
        ).use { c ->
            c.map {
                ReceiptItem(
                    id = it.getLong(0), receiptId = it.getLong(1), position = it.getInt(2),
                    name = it.str(3), code = it.str(4), quantity = it.dbl(5), unit = it.str(6),
                    unitPrice = it.dbl(7), totalCents = it.lng(8),
                )
            }
        }
    }

    /** An already-saved receipt with this access key, in any ledger, with that ledger's name. */
    suspend fun findByAccessKey(key: String): Pair<Receipt, String>? = io {
        db.readableDatabase.rawQuery(
            "SELECT ${RECEIPT_COLS.split(", ").joinToString(", ") { "r.$it" }}, l.name " +
                "FROM receipts r JOIN ledgers l ON l.id = r.ledger_id WHERE r.access_key = ? LIMIT 1",
            arrayOf(key)
        ).use { c -> if (c.moveToFirst()) c.toReceipt() to c.getString(RECEIPT_COL_COUNT) else null }
    }

    /** Saves a receipt and its items in one go, giving it the ledger's next number. Returns the new id. */
    suspend fun insertReceipt(r: Receipt, items: List<ReceiptItem>, rawPage: String?): Long = io {
        val w = db.writableDatabase
        w.beginTransaction()
        val newId = try {
            val seq = w.rawQuery("SELECT next_seq FROM ledgers WHERE id = ?", arrayOf(r.ledgerId.toString()))
                .use { c -> if (c.moveToFirst()) c.getLong(0) else throw IllegalStateException("Ledger ${r.ledgerId} not found") }
            w.execSQL("UPDATE ledgers SET next_seq = next_seq + 1 WHERE id = ?", arrayOf<Any>(r.ledgerId))

            val id = w.insertOrThrow("receipts", null, ContentValues().apply {
                put("ledger_id", r.ledgerId)
                put("seq", seq)
                put("source", r.source.name)
                put("status", r.status.name)
                put("store_name", r.storeName)
                put("cnpj", r.cnpj)
                put("address", r.address)
                put("issued_at", r.issuedAt)
                put("date_estimated", if (r.dateEstimated) 1 else 0)
                put("captured_at", r.capturedAt)
                put("subtotal_cents", r.subtotalCents)
                put("discount_cents", r.discountCents)
                put("total_cents", r.totalCents)
                put("taxes_cents", r.taxesCents)
                put("items_count", items.size)
                put("payment_method", r.paymentMethod)
                put("paid_cents", r.paidCents)
                put("access_key", r.accessKey)
                put("note_number", r.noteNumber)
                put("series", r.series)
                put("protocol", r.protocol)
                put("state", r.state)
                put("qr_text", r.qrText)
                put("raw_page", rawPage)
                put("notes", r.notes)
            })
            items.forEachIndexed { i, item ->
                w.insertOrThrow("receipt_items", null, ContentValues().apply {
                    put("receipt_id", id)
                    put("position", i + 1)
                    put("name", item.name)
                    put("code", item.code)
                    put("quantity", item.quantity)
                    put("unit", item.unit)
                    put("unit_price", item.unitPrice)
                    put("total_cents", item.totalCents)
                })
            }
            w.setTransactionSuccessful()
            id
        } finally {
            w.endTransaction()
        }
        changed()
        newId
    }

    suspend fun deleteReceipt(id: Long) = io {
        db.writableDatabase.delete("receipts", "id = ?", arrayOf(id.toString()))
        changed()
    }

    // ---------- helpers ----------

    private fun rangeWhere(ledgerId: Long, from: Long?, to: Long?): Pair<String, Array<String>> {
        val parts = mutableListOf("ledger_id = ?")
        val args = mutableListOf(ledgerId.toString())
        if (from != null) { parts += "issued_at >= ?"; args += from.toString() }
        if (to != null) { parts += "issued_at < ?"; args += to.toString() }
        return parts.joinToString(" AND ") to args.toTypedArray()
    }

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private fun Cursor.toReceipt() = Receipt(
        id = getLong(0), ledgerId = getLong(1), seq = getLong(2),
        source = enumOr(str(3), ReceiptSource.MANUAL),
        status = enumOr(str(4), TrustStatus.UNVERIFIED),
        storeName = str(5), cnpj = str(6), address = str(7),
        issuedAt = getLong(8), dateEstimated = getInt(9) != 0, capturedAt = getLong(10),
        subtotalCents = lng(11), discountCents = lng(12), totalCents = lng(13), taxesCents = lng(14),
        itemsCount = getInt(15), paymentMethod = str(16), paidCents = lng(17),
        accessKey = str(18), noteNumber = str(19), series = str(20), protocol = str(21),
        state = str(22), qrText = str(23), notes = str(24),
    )

    companion object {
        private const val RECEIPT_COLS =
            "id, ledger_id, seq, source, status, store_name, cnpj, address, issued_at, date_estimated, captured_at, " +
                "subtotal_cents, discount_cents, total_cents, taxes_cents, items_count, payment_method, paid_cents, " +
                "access_key, note_number, series, protocol, state, qr_text, notes"
        private const val RECEIPT_COL_COUNT = 25

        private inline fun <reified E : Enum<E>> enumOr(name: String?, fallback: E): E =
            enumValues<E>().firstOrNull { it.name == name } ?: fallback
    }
}

private fun <T> Cursor.map(block: (Cursor) -> T): List<T> {
    val out = ArrayList<T>(count)
    while (moveToNext()) out += block(this)
    return out
}

private fun Cursor.str(i: Int): String? = if (isNull(i)) null else getString(i)
private fun Cursor.lng(i: Int): Long? = if (isNull(i)) null else getLong(i)
private fun Cursor.dbl(i: Int): Double? = if (isNull(i)) null else getDouble(i)
