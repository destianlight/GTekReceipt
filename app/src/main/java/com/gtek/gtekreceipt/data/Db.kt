package com.gtek.gtekreceipt.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.gtek.gtekreceipt.ai.SEED_GROUPS

/**
 * Local SQLite database (on the phone only). Plain SQLite instead of Room keeps the build simple.
 *
 * Version 3 is the baseline. From version 4 on, upgrades keep the user's data (see [Schema] and onUpgrade).
 */
class Db(private val context: Context) : SQLiteOpenHelper(context, "gtekreceipt.db", null, VERSION) {

    /** The database file, for the chat's separate read-only connection. */
    fun path(): String = context.getDatabasePath(databaseName).path


    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        Schema.V3.forEach { db.execSQL(it) }
        seed(db)
        Schema.V4.forEach { db.execSQL(it) }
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

    /**
     * Upgrades keep the user's data. Versions before 3 were development builds and are recreated.
     * Each later version adds its step here, in order.
     */
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            recreate(db)
            return
        }
        if (oldVersion < 4) Schema.V4.forEach { db.execSQL(it) }
    }

    /** Only for pre-baseline development databases (version 1–2). */
    private fun recreate(db: SQLiteDatabase) {
        val order = listOf("receipt_items", "product_categories", "receipts", "categories", "category_groups", "ledgers")
        val others = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' AND name <> 'android_metadata'", null
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }.filter { it !in order }
        (order + others).forEach { db.execSQL("DROP TABLE IF EXISTS \"$it\"") }
        onCreate(db)
    }

    companion object {
        const val VERSION = 4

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
