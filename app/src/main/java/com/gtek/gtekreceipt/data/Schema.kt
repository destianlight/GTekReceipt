package com.gtek.gtekreceipt.data

/**
 * The database schema, version by version. Kept as plain SQL strings (no Android) so the
 * upgrade steps can be tested on a real SQLite file off the phone.
 *
 * Rule from version 4 on: never drop user data. Each new version adds a list here and an
 * upgrade step in Db.onUpgrade.
 */
object Schema {
    /** Version 3: the baseline (ledgers, receipts, items, categories, groups, product memory). */
    val V3: List<String> = listOf(
        """
            CREATE TABLE ledgers (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                color INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                next_seq INTEGER NOT NULL DEFAULT 1
            )
        """.trimIndent(),
        """
            CREATE TABLE receipts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ledger_id INTEGER NOT NULL REFERENCES ledgers(id) ON DELETE CASCADE,
                seq INTEGER NOT NULL,
                source TEXT NOT NULL,
                status TEXT NOT NULL,
                store_name TEXT,
                cnpj TEXT,
                address TEXT,
                issued_at INTEGER NOT NULL,
                date_estimated INTEGER NOT NULL DEFAULT 0,
                captured_at INTEGER NOT NULL,
                subtotal_cents INTEGER,
                discount_cents INTEGER,
                total_cents INTEGER,
                taxes_cents INTEGER,
                items_count INTEGER NOT NULL DEFAULT 0,
                payment_method TEXT,
                paid_cents INTEGER,
                access_key TEXT,
                note_number TEXT,
                series TEXT,
                protocol TEXT,
                state TEXT,
                qr_text TEXT,
                raw_page TEXT,
                notes TEXT
            )
        """.trimIndent(),
        "CREATE INDEX idx_receipts_ledger_date ON receipts(ledger_id, issued_at)",
        "CREATE INDEX idx_receipts_key ON receipts(access_key)",
        """
            CREATE TABLE category_groups (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                color INTEGER NOT NULL,
                created_at INTEGER NOT NULL
            )
        """.trimIndent(),
        "CREATE UNIQUE INDEX idx_groups_name ON category_groups(name COLLATE NOCASE)",
        """
            CREATE TABLE categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                color INTEGER NOT NULL,
                group_id INTEGER REFERENCES category_groups(id) ON DELETE SET NULL,
                group_locked INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
        """.trimIndent(),
        "CREATE UNIQUE INDEX idx_categories_name ON categories(name COLLATE NOCASE)",
        """
            CREATE TABLE product_categories (
                product_key TEXT PRIMARY KEY,
                category_id INTEGER NOT NULL REFERENCES categories(id) ON DELETE CASCADE,
                source TEXT NOT NULL,
                provider TEXT,
                updated_at INTEGER NOT NULL
            )
        """.trimIndent(),
        """
            CREATE TABLE receipt_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                receipt_id INTEGER NOT NULL REFERENCES receipts(id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                name TEXT,
                code TEXT,
                quantity REAL,
                unit TEXT,
                unit_price REAL,
                total_cents INTEGER,
                product_key TEXT,
                category_id INTEGER REFERENCES categories(id) ON DELETE SET NULL,
                category_provider TEXT
            )
        """.trimIndent(),
        "CREATE INDEX idx_items_receipt ON receipt_items(receipt_id)",
        "CREATE INDEX idx_items_key ON receipt_items(product_key)",
        "CREATE INDEX idx_items_category ON receipt_items(category_id)",
    )

    /**
     * Version 4: AI log, chat history, and the two read-only views the chat's SQL runs on
     * (dates in Brasília time, money in reais).
     */
    val V4: List<String> = listOf(
        """
            CREATE TABLE ai_log (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                at INTEGER NOT NULL,
                provider TEXT NOT NULL,
                model TEXT,
                task TEXT NOT NULL,
                detail TEXT,
                ok INTEGER NOT NULL,
                ms INTEGER NOT NULL,
                tokens_in INTEGER,
                tokens_out INTEGER,
                error TEXT,
                request TEXT,
                response TEXT
            )
        """.trimIndent(),
        "CREATE INDEX idx_ai_log_at ON ai_log(at)",
        """
            CREATE TABLE chat_messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ledger_id INTEGER NOT NULL REFERENCES ledgers(id) ON DELETE CASCADE,
                conversation INTEGER NOT NULL,
                at INTEGER NOT NULL,
                role TEXT NOT NULL,
                text TEXT NOT NULL,
                payload TEXT
            )
        """.trimIndent(),
        "CREATE INDEX idx_chat_ledger ON chat_messages(ledger_id, conversation, id)",
        """
            CREATE VIEW v_recibos AS
            SELECT r.id AS recibo_id, r.ledger_id AS livro_id,
                datetime(r.issued_at / 1000, 'unixepoch', '-3 hours') AS data,
                date(r.issued_at / 1000, 'unixepoch', '-3 hours') AS dia,
                strftime('%Y-%m', r.issued_at / 1000, 'unixepoch', '-3 hours') AS mes,
                strftime('%Y', r.issued_at / 1000, 'unixepoch', '-3 hours') AS ano,
                r.store_name AS loja, r.cnpj AS cnpj,
                r.total_cents / 100.0 AS total, r.discount_cents / 100.0 AS desconto, r.taxes_cents / 100.0 AS tributos,
                r.items_count AS itens, r.payment_method AS pagamento, r.status AS situacao
            FROM receipts r
        """.trimIndent(),
        """
            CREATE VIEW v_itens AS
            SELECT i.id AS item_id, i.receipt_id AS recibo_id, r.ledger_id AS livro_id,
                datetime(r.issued_at / 1000, 'unixepoch', '-3 hours') AS data,
                date(r.issued_at / 1000, 'unixepoch', '-3 hours') AS dia,
                strftime('%Y-%m', r.issued_at / 1000, 'unixepoch', '-3 hours') AS mes,
                strftime('%Y', r.issued_at / 1000, 'unixepoch', '-3 hours') AS ano,
                r.store_name AS loja, r.cnpj AS cnpj,
                i.name AS produto, i.code AS codigo, i.quantity AS quantidade, i.unit AS unidade,
                i.unit_price AS preco_unitario, i.total_cents / 100.0 AS total,
                c.name AS categoria, g.name AS grupo, r.payment_method AS pagamento
            FROM receipt_items i
            JOIN receipts r ON r.id = i.receipt_id
            LEFT JOIN categories c ON c.id = i.category_id
            LEFT JOIN category_groups g ON g.id = c.group_id
        """.trimIndent(),
    )
}
