package com.gtek.gtekreceipt.data

import android.content.Context

/** Small settings kept on the phone. The language choice itself is stored by AppCompat. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var currentLedgerId: Long
        get() = sp.getLong("current_ledger", -1L)
        set(v) = sp.edit().putLong("current_ledger", v).apply()
}
