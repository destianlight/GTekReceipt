package com.gtek.gtekreceipt

import android.app.Application
import com.gtek.gtekreceipt.ai.AiChain
import com.gtek.gtekreceipt.ai.AiPrefs
import com.gtek.gtekreceipt.ai.CategoryJob
import com.gtek.gtekreceipt.data.Db
import com.gtek.gtekreceipt.data.Prefs
import com.gtek.gtekreceipt.data.Repo

class App : Application() {
    val repo by lazy { Repo(Db(this)) }
    val prefs by lazy { Prefs(this) }
    val aiPrefs by lazy { AiPrefs(this) }

    /** A provider chain that writes every call to the AI log. */
    fun newChain(): AiChain = AiChain(aiPrefs).apply { logger = { repo.logAi(it) } }

    val categoryJob by lazy { CategoryJob(repo) { newChain() } }
}
