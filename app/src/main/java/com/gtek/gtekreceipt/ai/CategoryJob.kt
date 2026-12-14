package com.gtek.gtekreceipt.ai

import com.gtek.gtekreceipt.data.Repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What the categoriser is doing, for the Categories screen. */
data class CategoryStatus(
    val running: Boolean = false,
    val uncategorised: Int = 0,
    /** Set when the last run stopped because every provider failed. */
    val lastError: String? = null,
    val noKeys: Boolean = false,
    val lastProvider: Provider? = null,
)

/**
 * Sorts uncategorised items: first from the products the app already remembers, then by asking the AI
 * chain about the rest (a batch of product names per request). Runs one at a time.
 */
class CategoryJob(private val repo: Repo, private val prefs: AiPrefs) {
    private val mutex = Mutex()
    private val _status = MutableStateFlow(CategoryStatus())
    val status: StateFlow<CategoryStatus> = _status

    /** Called when a provider refuses its key, so the user can fix it. */
    var onInvalidKey: (Provider) -> Unit = {}

    suspend fun refreshCount() {
        _status.value = _status.value.copy(uncategorised = repo.uncategorisedCount())
    }

    suspend fun run() {
        if (mutex.isLocked) return
        mutex.withLock {
            _status.value = _status.value.copy(running = true, lastError = null, noKeys = false)
            try {
                repo.applyRemembered()
                val pending = repo.pendingProducts()
                if (pending.isEmpty()) return@withLock
                val keyById = pending.associate { it.second.id to it.first }
                val warned = mutableSetOf<Provider>()
                val chain = AiChain(prefs).apply {
                    onFailure = { f -> if (f is AiFailure.InvalidKey && warned.add(f.provider)) onInvalidKey(f.provider) }
                }
                for (batch in pending.map { it.second }.chunked(Categorize.BATCH)) {
                    val existing = repo.categories().map { it.name }
                    val allowNew = existing.size < Categorize.MAX_CATEGORIES
                    val answer = try {
                        withContext(Dispatchers.IO) { chain.categorize(existing, batch, allowNew) }
                    } catch (e: AllProvidersFailed) {
                        _status.value = _status.value.copy(lastError = e.message, noKeys = e.noKeys)
                        return@withLock
                    }
                    for ((id, name) in answer.categories) {
                        val key = keyById[id] ?: continue
                        val catId = repo.findOrCreateCategory(name, create = allowNew)
                            ?: repo.findOrCreateCategory("Outros", create = true)
                            ?: continue
                        repo.rememberCategory(key, catId, fromUser = false, provider = answer.provider.name)
                    }
                    _status.value = _status.value.copy(lastProvider = answer.provider)
                }
            } finally {
                _status.value = _status.value.copy(running = false, uncategorised = repo.uncategorisedCount())
            }
        }
    }
}
