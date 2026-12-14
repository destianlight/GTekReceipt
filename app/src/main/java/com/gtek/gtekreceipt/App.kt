package com.gtek.gtekreceipt

import android.app.Application
import com.gtek.gtekreceipt.data.Db
import com.gtek.gtekreceipt.data.Prefs
import com.gtek.gtekreceipt.data.Repo

class App : Application() {
    val repo by lazy { Repo(Db(this)) }
    val prefs by lazy { Prefs(this) }
}
