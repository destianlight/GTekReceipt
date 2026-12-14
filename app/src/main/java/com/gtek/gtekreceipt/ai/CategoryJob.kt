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
    /** Products being sorted in this run, and how many are done (for "8 de 23"). */
    val total: Int = 0,
    val done: Int = 0,
)

/**
 * Sorts uncategorised items: first from the products the app already remembers, then by asking the AI
 * chain about the rest (a batch of product names per request). Runs one at a time.
 */
class CategoryJob(private val repo: Repo, private val newChain: () -> AiChain) {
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
            _status.value = _status.value.copy(running = true, lastError = null, noKeys = false, total = 0, done = 0)
            try {
                repo.applyRemembered()
                val pending = repo.pendingProducts()
                val keyById = pending.associate { it.second.id to it.first }
                _status.value = _status.value.copy(total = pending.size, done = 0)
                val warned = mutableSetOf<Provider>()
                val chain = newChain().apply {
                    onFailure = { f -> if (f is AiFailure.InvalidKey && warned.add(f.provider)) onInvalidKey(f.provider) }
                }
                // Item batches; then one more request only if some categories still have no group.
                val batches: List<List<CatQuestion>> = pending.map { it.second }.chunked(Categorize.BATCH)
                for (batch in batches + listOf(emptyList())) {
                    val cats = repo.categories()
                    val groups = repo.groups()
                    val ungrouped = cats.filter { it.groupId == null }.map { it.name }
                    if (batch.isEmpty() && ungrouped.isEmpty()) break
                    val info = groups.map { g -> GroupInfo(g.name, cats.filter { it.groupId == g.id }.map { it.name }) }
                    val allowNewCategory = cats.size < Categorize.MAX_CATEGORIES
                    val allowNewGroup = groups.size < Categorize.MAX_GROUPS
                    val answer = try {
                        withContext(Dispatchers.IO) { chain.categorize(info, ungrouped, batch, allowNewCategory, allowNewGroup) }
                    } catch (e: AllProvidersFailed) {
                        _status.value = _status.value.copy(lastError = e.message, noKeys = e.noKeys)
                        return@withLock
                    }
                    // Items: category first, then its group when the category has none yet.
                    for ((id, a) in answer.reply.items) {
                        val key = keyById[id] ?: continue
                        val catId = repo.findOrCreateCategory(a.category, create = allowNewCategory)
                            ?: repo.findOrCreateCategory("Outros", create = true)
                            ?: continue
                        a.group?.let { assignGroup(catId, it, allowNewGroup) }
                        repo.rememberCategory(key, catId, fromUser = false, provider = answer.provider.name)
                    }
                    // Groups for categories that had none.
                    for ((catName, groupName) in answer.reply.groupOf) {
                        val catId = repo.findOrCreateCategory(catName, create = false) ?: continue
                        assignGroup(catId, groupName, allowNewGroup)
                    }
                    _status.value = _status.value.copy(
                        lastProvider = answer.provider,
                        done = (_status.value.done + batch.size).coerceAtMost(_status.value.total),
                    )
                }
            } finally {
                _status.value = _status.value.copy(running = false, uncategorised = repo.uncategorisedCount())
            }
        }
    }

    /** Gives a category the AI's group, but only if it has none yet (and the user hasn't chosen one). */
    private suspend fun assignGroup(categoryId: Long, groupName: String, allowNewGroup: Boolean) {
        val cat = repo.categories().firstOrNull { it.id == categoryId } ?: return
        if (cat.groupId != null || cat.groupLocked) return
        val groupId = repo.findOrCreateGroup(groupName, create = allowNewGroup)
            ?: repo.findOrCreateGroup("Outros", create = true)
            ?: return
        repo.setCategoryGroup(categoryId, groupId, fromUser = false)
    }
}
