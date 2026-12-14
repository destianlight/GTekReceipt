package com.gtek.gtekreceipt.data

import android.content.Context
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // No upgrades yet.
    }

    companion object {
        const val VERSION = 1
    }
}
