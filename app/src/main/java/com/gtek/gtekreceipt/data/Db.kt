package com.gtek.gtekreceipt.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.gtek.gtekreceipt.ai.SEED_GROUPS

/**
 * Local SQLite database (on the phone only). Plain SQLite instead of Room keeps the build simple.
 *
 * Still in development: an older database is simply wiped and recreated (no migrations yet).
 * Once real data matters, bump VERSION and add proper upgrade steps instead of dropping tables.
 */
class Db(context: Context) : SQLiteOpenHelper(context, "gtekreceipt.db", null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE ledgers (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                color INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                next_seq INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
        db.execSQL(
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
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_receipts_ledger_date ON receipts(ledger_id, issued_at)")
        db.execSQL("CREATE INDEX idx_receipts_key ON receipts(access_key)")

        // Category groups (shared by all ledgers). Managed mainly by the AI; the user can edit them.
        db.execSQL(
            """
            CREATE TABLE category_groups (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                color INTEGER NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_groups_name ON category_groups(name COLLATE NOCASE)")

        // Categories. group_locked = 1 when the user chose the group (the AI never moves it then).
        db.execSQL(
            """
            CREATE TABLE categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                color INTEGER NOT NULL,
                group_id INTEGER REFERENCES category_groups(id) ON DELETE SET NULL,
                group_locked INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_categories_name ON categories(name COLLATE NOCASE)")

        // The remembered category of each product (by normalised name). source = "ai" or "user".
        db.execSQL(
            """
            CREATE TABLE product_categories (
                product_key TEXT PRIMARY KEY,
                category_id INTEGER NOT NULL REFERENCES categories(id) ON DELETE CASCADE,
                source TEXT NOT NULL,
                provider TEXT,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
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
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_items_receipt ON receipt_items(receipt_id)")
        db.execSQL("CREATE INDEX idx_items_key ON receipt_items(product_key)")
        db.execSQL("CREATE INDEX idx_items_category ON receipt_items(category_id)")

        seed(db)
    }

    /** The 5 starting groups and 12 starting categories. */
    private fun seed(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        var catIndex = 0
        SEED_GROUPS.forEachIndexed { gi, (group, categories) ->
            val groupId = db.insert("category_groups", null, ContentValues().apply {
                put("name", group)
                put("color", GROUP_COLORS[gi % GROUP_COLORS.size])
                put("created_at", now + gi)
            })
            categories.forEach { name ->
                db.insert("categories", null, ContentValues().apply {
                    put("name", name)
                    put("color", CATEGORY_COLORS[catIndex % CATEGORY_COLORS.size])
                    put("group_id", groupId)
                    put("created_at", now + catIndex)
                })
                catIndex++
            }
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = recreate(db)

    override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = recreate(db)

    /**
     * Development only: drop everything and start fresh.
     * Runs inside SQLite's upgrade transaction, where foreign keys can't be switched off,
     * so child tables are dropped before the tables they point to.
     */
    private fun recreate(db: SQLiteDatabase) {
        val order = listOf("receipt_items", "product_categories", "receipts", "categories", "category_groups", "ledgers")
        val others = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name <> 'android_metadata'", null
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }.filter { it !in order }
        (order + others).forEach { db.execSQL("DROP TABLE IF EXISTS \"$it\"") }
        onCreate(db)
    }

    companion object {
        const val VERSION = 3

        /** Category colours (ARGB), used in turn for new categories. */
        val CATEGORY_COLORS = listOf(
            0xFF2FD39A, 0xFF6EA8FF, 0xFFAED581, 0xFFFF8A65, 0xFFFFC83D, 0xFFB0BEC5,
            0xFF4DD0E1, 0xFFB388FF, 0xFFFFAB91, 0xFFFF6B9A, 0xFF81C784, 0xFF90A4AE,
            0xFFF06292, 0xFF9575CD, 0xFF4FC3F7, 0xFFDCE775,
        ).map { it.toInt() }

        /** Group colours (ARGB), strong and far apart so donut slices are easy to tell apart. */
        val GROUP_COLORS = listOf(
            0xFF2FD39A, 0xFF6EA8FF, 0xFFFF8A65, 0xFFFFC83D, 0xFF90A4AE,
            0xFFB388FF, 0xFFFF6B9A, 0xFF4DD0E1, 0xFFAED581, 0xFFF06292,
        ).map { it.toInt() }
    }
}
