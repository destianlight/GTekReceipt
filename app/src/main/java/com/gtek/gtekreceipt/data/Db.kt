package com.gtek.gtekreceipt.data

import android.content.ContentValues
import android.content.Context
import com.gtek.gtekreceipt.ai.Categorize
import com.gtek.gtekreceipt.ai.SEED_CATEGORIES
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Local SQLite database (on the phone only). Plain SQLite instead of Room keeps the build simple.
 * Version 1. When the schema changes, bump VERSION and add the step in onUpgrade; never drop data.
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
                total_cents INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_items_receipt ON receipt_items(receipt_id)")
        upgradeTo2(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) upgradeTo2(db)
    }

    /** Version 2: categories (shared by all ledgers), the remembered category per product, and each item's category. */
    private fun upgradeTo2(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                color INTEGER NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_categories_name ON categories(name COLLATE NOCASE)")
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
        db.execSQL("ALTER TABLE receipt_items ADD COLUMN category_id INTEGER REFERENCES categories(id) ON DELETE SET NULL")
        db.execSQL("ALTER TABLE receipt_items ADD COLUMN product_key TEXT")
        db.execSQL("ALTER TABLE receipt_items ADD COLUMN category_provider TEXT")
        db.execSQL("CREATE INDEX idx_items_key ON receipt_items(product_key)")
        db.execSQL("CREATE INDEX idx_items_category ON receipt_items(category_id)")

        val now = System.currentTimeMillis()
        SEED_CATEGORIES.forEachIndexed { i, name ->
            db.insert("categories", null, ContentValues().apply {
                put("name", name)
                put("color", CATEGORY_COLORS[i % CATEGORY_COLORS.size])
                put("created_at", now + i)
            })
        }

        // Product keys for items saved before version 2.
        db.rawQuery("SELECT id, name FROM receipt_items WHERE name IS NOT NULL", null).use { c ->
            while (c.moveToNext()) {
                db.execSQL(
                    "UPDATE receipt_items SET product_key = ? WHERE id = ?",
                    arrayOf<Any>(Categorize.productKey(c.getString(1)), c.getLong(0)),
                )
            }
        }
    }

    companion object {
        const val VERSION = 2

        /** Category colours (ARGB), used in turn for new categories. */
        val CATEGORY_COLORS = listOf(
            0xFF2FD39A, 0xFF6EA8FF, 0xFFAED581, 0xFFFF8A65, 0xFFFFC83D, 0xFFB0BEC5,
            0xFF4DD0E1, 0xFFB388FF, 0xFFFFAB91, 0xFFFF6B9A, 0xFF81C784, 0xFF90A4AE,
            0xFFF06292, 0xFF9575CD, 0xFF4FC3F7, 0xFFDCE775,
        ).map { it.toInt() }
    }
}
