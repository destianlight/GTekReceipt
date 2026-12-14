package com.gtek.gtekreceipt.data

import android.content.ContentValues
import android.database.Cursor
import com.gtek.gtekreceipt.ai.Categorize
import com.gtek.gtekreceipt.ai.CatQuestion
import com.gtek.gtekreceipt.ai.AiLogEntry
import com.gtek.gtekreceipt.ai.QueryResult
import com.gtek.gtekreceipt.ai.SqlGuard
import android.database.sqlite.SQLiteDatabase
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
            "SELECT id, receipt_id, position, name, code, quantity, unit, unit_price, total_cents, category_id " +
                "FROM receipt_items WHERE receipt_id = ? ORDER BY position",
            arrayOf(receiptId.toString())
        ).use { c ->
            c.map {
                ReceiptItem(
                    id = it.getLong(0), receiptId = it.getLong(1), position = it.getInt(2),
                    name = it.str(3), code = it.str(4), quantity = it.dbl(5), unit = it.str(6),
                    unitPrice = it.dbl(7), totalCents = it.lng(8), categoryId = it.lng(9),
                )
            }
        }
    }

    /** All items of the receipts in a ledger and date range (same range rules as [receipts]). */
    suspend fun itemsInRange(ledgerId: Long, from: Long?, to: Long?): List<ReceiptItem> = io {
        val (where, args) = rangeWhere(ledgerId, from, to)
        val w = where.replace("ledger_id", "r.ledger_id").replace("issued_at", "r.issued_at")
        db.readableDatabase.rawQuery(
            "SELECT i.id, i.receipt_id, i.position, i.name, i.code, i.quantity, i.unit, i.unit_price, i.total_cents, i.category_id " +
                "FROM receipt_items i JOIN receipts r ON r.id = i.receipt_id WHERE $w ORDER BY i.receipt_id, i.position",
            args
        ).use { c ->
            c.map {
                ReceiptItem(
                    id = it.getLong(0), receiptId = it.getLong(1), position = it.getInt(2),
                    name = it.str(3), code = it.str(4), quantity = it.dbl(5), unit = it.str(6),
                    unitPrice = it.dbl(7), totalCents = it.lng(8), categoryId = it.lng(9),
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
                    item.name?.let { n ->
                        val key = Categorize.productKey(n)
                        put("product_key", key)
                        // Already known product: use its remembered category straight away.
                        w.rawQuery("SELECT category_id, provider FROM product_categories WHERE product_key = ?", arrayOf(key)).use { c ->
                            if (c.moveToFirst()) {
                                put("category_id", c.getLong(0))
                                put("category_provider", if (c.isNull(1)) null else c.getString(1))
                            }
                        }
                    }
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

    // ---------- Categories ----------

    /** All categories with how many items and how much money they hold (all ledgers). */
    suspend fun categories(): List<Category> = io {
        db.readableDatabase.rawQuery(
            """
            SELECT c.id, c.name, c.color, COUNT(i.id), COALESCE(SUM(i.total_cents), 0), c.group_id, c.group_locked
            FROM categories c LEFT JOIN receipt_items i ON i.category_id = c.id
            GROUP BY c.id ORDER BY c.name COLLATE NOCASE
            """.trimIndent(), null
        ).use { c ->
            c.map {
                Category(it.getLong(0), it.getString(1), it.getInt(2), it.getInt(3), it.getLong(4), it.lng(5), it.getInt(6) != 0)
            }
        }
    }

    // ---------- Category groups ----------

    suspend fun groups(): List<CategoryGroup> = io {
        db.readableDatabase.rawQuery("SELECT id, name, color FROM category_groups ORDER BY created_at", null)
            .use { c -> c.map { CategoryGroup(it.getLong(0), it.getString(1), it.getInt(2)) } }
    }

    /** Id of the group with this name (matched without case/accents), creating it when [create] is true. */
    suspend fun findOrCreateGroup(name: String, create: Boolean): Long? = io {
        val clean = Categorize.cleanName(name) ?: return@io null
        val fold = Categorize.fold(clean)
        val all = db.readableDatabase.rawQuery("SELECT id, name FROM category_groups", null)
            .use { c -> c.map { it.getLong(0) to it.getString(1) } }
        val existing = all.firstOrNull { Categorize.fold(it.second) == fold }?.first
        if (existing != null || !create) return@io existing
        val id = db.writableDatabase.insertOrThrow("category_groups", null, ContentValues().apply {
            put("name", clean)
            put("color", Db.GROUP_COLORS[all.size % Db.GROUP_COLORS.size])
            put("created_at", System.currentTimeMillis())
        })
        changed()
        id
    }

    /**
     * Puts a category in a group. From the AI: only when the user hasn't chosen the group.
     * From the user: locks it, so the AI never moves it back. [groupId] null = no group.
     */
    suspend fun setCategoryGroup(categoryId: Long, groupId: Long?, fromUser: Boolean) = io {
        val w = db.writableDatabase
        if (fromUser) {
            w.execSQL(
                "UPDATE categories SET group_id = ?, group_locked = ? WHERE id = ?",
                arrayOf<Any?>(groupId, if (groupId != null) 1 else 0, categoryId),
            )
        } else {
            w.execSQL(
                "UPDATE categories SET group_id = ? WHERE id = ? AND group_locked = 0",
                arrayOf<Any?>(groupId, categoryId),
            )
        }
        changed()
    }

    /** Renames / recolours a group. Returns false when another group already has that name. */
    suspend fun updateGroup(id: Long, name: String, color: Int): Boolean = io {
        val clean = Categorize.cleanName(name) ?: return@io false
        val fold = Categorize.fold(clean)
        val clash = db.readableDatabase.rawQuery("SELECT name FROM category_groups WHERE id <> ?", arrayOf(id.toString()))
            .use { c -> c.map { it.getString(0) } }.any { Categorize.fold(it) == fold }
        if (clash) return@io false
        db.writableDatabase.update("category_groups", ContentValues().apply {
            put("name", clean)
            put("color", color)
        }, "id = ?", arrayOf(id.toString()))
        changed()
        true
    }

    /** Deletes a group. Its categories lose their group (and any user lock), so the AI regroups them. */
    suspend fun deleteGroup(id: Long) = io {
        val w = db.writableDatabase
        w.execSQL("UPDATE categories SET group_locked = 0 WHERE group_id = ?", arrayOf<Any>(id))
        w.delete("category_groups", "id = ?", arrayOf(id.toString()))
        changed()
    }

    /**
     * Returns the id of the category with this name, creating it when [create] is true.
     * Names are matched without case or accents ("laticinios" finds "Laticínios").
     */
    suspend fun findOrCreateCategory(name: String, create: Boolean): Long? = io {
        val clean = Categorize.cleanName(name) ?: return@io null
        val fold = Categorize.fold(clean)
        val existing = db.readableDatabase.rawQuery("SELECT id, name FROM categories", null).use { c ->
            c.map { it.getLong(0) to it.getString(1) }
        }.firstOrNull { Categorize.fold(it.second) == fold }?.first
        if (existing != null || !create) return@io existing
        val count = db.readableDatabase.rawQuery("SELECT COUNT(*) FROM categories", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val id = db.writableDatabase.insertOrThrow("categories", null, ContentValues().apply {
            put("name", clean)
            put("color", Db.CATEGORY_COLORS[count % Db.CATEGORY_COLORS.size])
            put("created_at", System.currentTimeMillis())
        })
        changed()
        id
    }

    /** Renames / recolours. Returns false when another category already has that name. */
    suspend fun updateCategory(id: Long, name: String, color: Int): Boolean = io {
        val clean = Categorize.cleanName(name) ?: return@io false
        val fold = Categorize.fold(clean)
        val clash = db.readableDatabase.rawQuery("SELECT id, name FROM categories WHERE id <> ?", arrayOf(id.toString()))
            .use { c -> c.map { it.getString(1) } }.any { Categorize.fold(it) == fold }
        if (clash) return@io false
        db.writableDatabase.update("categories", ContentValues().apply {
            put("name", clean)
            put("color", color)
        }, "id = ?", arrayOf(id.toString()))
        changed()
        true
    }

    /** Deletes a category. Its items become uncategorised and their products are forgotten, so they get sorted again. */
    suspend fun deleteCategory(id: Long) = io {
        db.writableDatabase.delete("categories", "id = ?", arrayOf(id.toString()))
        changed()
    }

    /** Gives every uncategorised item whose product is already remembered its category. */
    suspend fun applyRemembered(): Int = io {
        val w = db.writableDatabase
        w.execSQL(
            """
            UPDATE receipt_items SET
                category_id = (SELECT pc.category_id FROM product_categories pc WHERE pc.product_key = receipt_items.product_key),
                category_provider = (SELECT pc.provider FROM product_categories pc WHERE pc.product_key = receipt_items.product_key)
            WHERE category_id IS NULL AND product_key IN (SELECT product_key FROM product_categories)
            """.trimIndent()
        )
        val n = w.compileStatement("SELECT changes()").simpleQueryForLong().toInt()
        if (n > 0) changed()
        n
    }

    /** Products (one per key) that still have uncategorised items, as questions for the AI. Key by question id. */
    suspend fun pendingProducts(): List<Pair<String, CatQuestion>> = io {
        db.readableDatabase.rawQuery(
            "SELECT product_key, MIN(name) FROM receipt_items WHERE category_id IS NULL AND product_key IS NOT NULL GROUP BY product_key",
            null
        ).use { c ->
            var n = 0
            c.map { n++; it.getString(0) to CatQuestion(n, it.getString(1)) }
        }
    }

    suspend fun uncategorisedCount(): Int = io {
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM receipt_items WHERE category_id IS NULL", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    /**
     * Remembers [categoryId] for a product and applies it.
     * From the AI ([fromUser] false): only fills items that have no category, and never overrides a user's choice.
     * From the user: becomes the rule and changes every item of that product.
     */
    suspend fun rememberCategory(productKey: String, categoryId: Long, fromUser: Boolean, provider: String?) = io {
        val w = db.writableDatabase
        w.beginTransaction()
        try {
            val existingSource = w.rawQuery("SELECT source FROM product_categories WHERE product_key = ?", arrayOf(productKey))
                .use { c -> if (c.moveToFirst()) c.getString(0) else null }
            if (fromUser || existingSource != "user") {
                w.insertWithOnConflict("product_categories", null, ContentValues().apply {
                    put("product_key", productKey)
                    put("category_id", categoryId)
                    put("source", if (fromUser) "user" else "ai")
                    put("provider", provider)
                    put("updated_at", System.currentTimeMillis())
                }, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
            }
            if (fromUser) {
                w.execSQL(
                    "UPDATE receipt_items SET category_id = ?, category_provider = NULL WHERE product_key = ?",
                    arrayOf<Any>(categoryId, productKey),
                )
            } else if (existingSource != "user") {
                w.execSQL(
                    "UPDATE receipt_items SET category_id = ?, category_provider = ? WHERE product_key = ? AND category_id IS NULL",
                    arrayOf<Any?>(categoryId, provider, productKey),
                )
            }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
        changed()
    }

    /** The user changes one item's category: it becomes the rule for that product everywhere. */
    suspend fun setItemCategory(itemId: Long, categoryId: Long) {
        val key: String = io {
            db.readableDatabase.rawQuery("SELECT product_key, name FROM receipt_items WHERE id = ?", arrayOf(itemId.toString()))
                .use { c ->
                    if (!c.moveToFirst()) null
                    else c.str(0) ?: c.str(1)?.let { Categorize.productKey(it) }
                }
        } ?: return
        io {
            db.writableDatabase.execSQL("UPDATE receipt_items SET product_key = ? WHERE id = ? AND product_key IS NULL", arrayOf<Any>(key, itemId))
        }
        rememberCategory(key, categoryId, fromUser = true, provider = null)
    }

    // ---------- Drill-down lists ----------

    /** Items for an items list, newest first. Range rules as in [receipts]. */
    suspend fun itemRows(ledgerId: Long, from: Long?, to: Long?, q: ItemQuery): List<ItemRow> = io {
        val parts = mutableListOf("r.ledger_id = ?")
        val args = mutableListOf(ledgerId.toString())
        if (from != null) { parts += "r.issued_at >= ?"; args += from.toString() }
        if (to != null) { parts += "r.issued_at < ?"; args += to.toString() }
        when (q.kind) {
            ItemKind.CATEGORY -> { parts += "i.category_id = ?"; args += (q.id ?: -1L).toString() }
            ItemKind.GROUP -> { parts += "i.category_id IN (SELECT id FROM categories WHERE group_id = ?)"; args += (q.id ?: -1L).toString() }
            ItemKind.NO_GROUP -> parts += "(i.category_id IS NULL OR i.category_id IN (SELECT id FROM categories WHERE group_id IS NULL))"
            ItemKind.UNCATEGORISED -> parts += "i.category_id IS NULL"
            ItemKind.PRODUCT -> {
                if (q.like) {
                    parts += "i.product_key LIKE ?"; args += "%" + Categorize.productKey(q.key.orEmpty()) + "%"
                } else {
                    parts += "i.product_key = ?"; args += q.key.orEmpty()
                }
            }
        }
        db.readableDatabase.rawQuery(
            "SELECT i.id, i.receipt_id, i.position, i.name, i.code, i.quantity, i.unit, i.unit_price, i.total_cents, i.category_id, " +
                "r.issued_at, r.store_name FROM receipt_items i JOIN receipts r ON r.id = i.receipt_id " +
                "WHERE ${parts.joinToString(" AND ")} ORDER BY r.issued_at DESC, i.position",
            args.toTypedArray()
        ).use { c ->
            c.map {
                ItemRow(
                    ReceiptItem(
                        id = it.getLong(0), receiptId = it.getLong(1), position = it.getInt(2),
                        name = it.str(3), code = it.str(4), quantity = it.dbl(5), unit = it.str(6),
                        unitPrice = it.dbl(7), totalCents = it.lng(8), categoryId = it.lng(9),
                    ),
                    it.getLong(1), it.getLong(10), it.str(11),
                )
            }
        }
    }

    /** Receipts for a receipts list, newest first. Range rules as in [receipts]. */
    suspend fun receiptsWhere(ledgerId: Long, from: Long?, to: Long?, q: ReceiptQuery): List<Receipt> = io {
        val parts = mutableListOf("ledger_id = ?")
        val args = mutableListOf(ledgerId.toString())
        if (q.kind != ReceiptKind.IDS) {
            if (from != null) { parts += "issued_at >= ?"; args += from.toString() }
            if (to != null) { parts += "issued_at < ?"; args += to.toString() }
        }
        when (q.kind) {
            ReceiptKind.STORE -> when {
                q.cnpj != null -> { parts += "cnpj = ?"; args += q.cnpj }
                q.value != null && q.like -> { parts += "store_name LIKE ?"; args += "%" + q.value + "%" }
                q.value != null -> { parts += "store_name = ?"; args += q.value }
                else -> parts += "store_name IS NULL AND cnpj IS NULL"
            }
            ReceiptKind.PAYMENT -> when {
                q.value != null && q.like -> { parts += "payment_method LIKE ?"; args += "%" + q.value + "%" }
                q.value != null -> { parts += "TRIM(payment_method) = ?"; args += q.value }
                else -> parts += "payment_method IS NULL"
            }
            ReceiptKind.IDS -> parts += if (q.ids.isEmpty()) "0" else "id IN (${q.ids.take(500).joinToString(",")})"
        }
        db.readableDatabase.rawQuery(
            "SELECT $RECEIPT_COLS FROM receipts WHERE ${parts.joinToString(" AND ")} ORDER BY issued_at DESC, id DESC",
            args.toTypedArray()
        ).use { c -> c.map { it.toReceipt() } }
    }

    // ---------- Chat ----------

    private val _chatChanges = MutableStateFlow(0L)
    val chatChanges: StateFlow<Long> = _chatChanges

    suspend fun latestConversation(ledgerId: Long): Long = io {
        db.readableDatabase.rawQuery("SELECT MAX(conversation) FROM chat_messages WHERE ledger_id = ?", arrayOf(ledgerId.toString()))
            .use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else 1L }
    }

    suspend fun conversations(ledgerId: Long): List<ConversationSummary> = io {
        db.readableDatabase.rawQuery(
            """
            SELECT conversation,
                   (SELECT text FROM chat_messages m2 WHERE m2.ledger_id = m.ledger_id AND m2.conversation = m.conversation
                        AND m2.role = 'user' ORDER BY id LIMIT 1),
                   MAX(at), COUNT(*)
            FROM chat_messages m WHERE ledger_id = ? GROUP BY conversation ORDER BY conversation DESC
            """.trimIndent(),
            arrayOf(ledgerId.toString())
        ).use { c -> c.map { ConversationSummary(it.getLong(0), it.str(1).orEmpty(), it.getLong(2), it.getInt(3)) } }
    }

    suspend fun chatMessages(ledgerId: Long, conversation: Long): List<ChatMessage> = io {
        db.readableDatabase.rawQuery(
            "SELECT id, conversation, at, role, text, payload FROM chat_messages WHERE ledger_id = ? AND conversation = ? ORDER BY id",
            arrayOf(ledgerId.toString(), conversation.toString())
        ).use { c -> c.map { ChatMessage(it.getLong(0), it.getLong(1), it.getLong(2), it.getString(3), it.getString(4), it.str(5)) } }
    }

    suspend fun addChatMessage(ledgerId: Long, conversation: Long, role: String, text: String, payload: String?): Long = io {
        val id = db.writableDatabase.insertOrThrow("chat_messages", null, ContentValues().apply {
            put("ledger_id", ledgerId)
            put("conversation", conversation)
            put("at", System.currentTimeMillis())
            put("role", role)
            put("text", text)
            put("payload", payload)
        })
        _chatChanges.value = _chatChanges.value + 1
        id
    }

    suspend fun deleteConversation(ledgerId: Long, conversation: Long) = io {
        db.writableDatabase.delete("chat_messages", "ledger_id = ? AND conversation = ?", arrayOf(ledgerId.toString(), conversation.toString()))
        _chatChanges.value = _chatChanges.value + 1
    }

    /**
     * Runs the chat's (already checked) SELECT on a separate read-only connection, where `recibos` and `itens`
     * are temporary views limited to [ledgerId]. Returns at most [SqlGuard.MAX_ROWS] + 1 rows.
     */
    suspend fun runChatQuery(ledgerId: Long, sql: String): QueryResult = io {
        db.readableDatabase // make sure the file exists and is upgraded
        val ro = SQLiteDatabase.openDatabase(db.path(), null, SQLiteDatabase.OPEN_READONLY)
        try {
            ro.execSQL("CREATE TEMP VIEW recibos AS SELECT * FROM main.v_recibos WHERE livro_id = $ledgerId")
            ro.execSQL("CREATE TEMP VIEW itens AS SELECT * FROM main.v_itens WHERE livro_id = $ledgerId")
            ro.rawQuery(sql, null).use { c ->
                val cols = c.columnNames.toList()
                val rows = ArrayList<List<Any?>>()
                while (c.moveToNext() && rows.size <= SqlGuard.MAX_ROWS) {
                    rows += cols.indices.map { i ->
                        when (c.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> null
                            Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                            Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                            Cursor.FIELD_TYPE_BLOB -> "(blob)"
                            else -> c.getString(i)
                        }
                    }
                }
                QueryResult(cols, rows)
            }
        } finally {
            ro.close()
        }
    }

    // ---------- AI log ----------

    private val _logChanges = MutableStateFlow(0L)
    val logChanges: StateFlow<Long> = _logChanges

    /** Called from the AI chain on its IO thread. */
    fun logAi(e: AiLogEntry) {
        db.writableDatabase.insert("ai_log", null, ContentValues().apply {
            put("at", e.at)
            put("provider", e.provider.name)
            put("model", e.model)
            put("task", e.task)
            put("detail", e.detail)
            put("ok", if (e.ok) 1 else 0)
            put("ms", e.ms)
            put("tokens_in", e.tokensIn)
            put("tokens_out", e.tokensOut)
            put("error", e.error?.take(2000))
            put("request", e.request)
            put("response", e.response)
        })
        _logChanges.value = _logChanges.value + 1
    }

    suspend fun aiLog(errorsOnly: Boolean, provider: String?): List<AiLogRow> = io {
        val parts = mutableListOf("1")
        val args = mutableListOf<String>()
        if (errorsOnly) parts += "ok = 0"
        if (provider != null) { parts += "provider = ?"; args += provider }
        db.readableDatabase.rawQuery(
            "SELECT id, at, provider, model, task, detail, ok, ms, tokens_in, tokens_out, error, request, response " +
                "FROM ai_log WHERE ${parts.joinToString(" AND ")} ORDER BY at DESC, id DESC LIMIT 1000",
            args.toTypedArray()
        ).use { c ->
            c.map {
                AiLogRow(
                    it.getLong(0), it.getLong(1), it.getString(2), it.str(3), it.getString(4), it.str(5), it.getInt(6) != 0,
                    it.getLong(7), it.lng(8)?.toInt(), it.lng(9)?.toInt(), it.str(10), it.str(11), it.str(12),
                )
            }
        }
    }

    suspend fun clearAiLog() = io {
        db.writableDatabase.delete("ai_log", null, null)
        _logChanges.value = _logChanges.value + 1
    }

    /** Keeps the last 30 days, at most 1,000 entries. */
    suspend fun pruneAiLog() = io {
        val w = db.writableDatabase
        w.delete("ai_log", "at < ?", arrayOf((System.currentTimeMillis() - 30L * 24 * 3600 * 1000).toString()))
        w.execSQL("DELETE FROM ai_log WHERE id NOT IN (SELECT id FROM ai_log ORDER BY at DESC, id DESC LIMIT 1000)")
    }

    /** Counters per provider name: today and this month are by the phone's clock. */
    suspend fun providerStats(dayStart: Long, monthStart: Long): Map<String, ProviderStats> = io {
        val out = HashMap<String, ProviderStats>()
        db.readableDatabase.rawQuery(
            """
            SELECT provider,
                   SUM(CASE WHEN at >= ? THEN 1 ELSE 0 END),
                   SUM(CASE WHEN at >= ? THEN 1 ELSE 0 END),
                   COUNT(*),
                   SUM(CASE WHEN at >= ? AND ok = 1 THEN 1 ELSE 0 END),
                   SUM(CASE WHEN at >= ? AND ok = 0 THEN 1 ELSE 0 END),
                   SUM(CASE WHEN at >= ? THEN COALESCE(tokens_in, 0) + COALESCE(tokens_out, 0) ELSE 0 END),
                   MAX(at)
            FROM ai_log GROUP BY provider
            """.trimIndent(),
            arrayOf(dayStart, monthStart, monthStart, monthStart, monthStart).map { it.toString() }.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                out[c.getString(0)] = ProviderStats(
                    today = c.getInt(1), month = c.getInt(2), total = c.getInt(3),
                    okMonth = c.getInt(4), failMonth = c.getInt(5), tokensMonth = c.getLong(6), lastAt = c.lng(7),
                )
            }
        }
        for ((name, st) in out.entries.toList()) {
            val lastModel = db.readableDatabase.rawQuery(
                "SELECT model FROM ai_log WHERE provider = ? AND ok = 1 ORDER BY at DESC LIMIT 1", arrayOf(name)
            ).use { c -> if (c.moveToFirst()) c.str(0) else null }
            val lastErr = db.readableDatabase.rawQuery(
                "SELECT at, error FROM ai_log WHERE provider = ? AND ok = 0 ORDER BY at DESC LIMIT 1", arrayOf(name)
            ).use { c -> if (c.moveToFirst()) c.getLong(0) to c.str(1) else null }
            out[name] = st.copy(lastModel = lastModel, lastErrorAt = lastErr?.first, lastError = lastErr?.second)
        }
        out
    }

    suspend fun errorsSince(since: Long): Int = io {
        db.readableDatabase.rawQuery("SELECT COUNT(*) FROM ai_log WHERE ok = 0 AND at >= ?", arrayOf(since.toString()))
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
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
