package com.gtek.gtekreceipt.ai

/** What the chain needs from the app's settings. */
interface AiSettings {
    fun key(p: Provider): String?
    /** A model the user typed in Settings, or null to use the default / a picked one. */
    fun userModel(p: Provider): String?
    /** A model picked earlier from the provider's list. */
    fun pickedModel(p: Provider): String?
    fun setPickedModel(p: Provider, model: String?)
    fun countUse(p: Provider)
}

data class ChainAnswer(val reply: CatReply, val provider: Provider, val model: String)

/** Every provider with a key failed (or none has a key). */
class AllProvidersFailed(val failures: List<AiFailure>, val noKeys: Boolean) :
    Exception(if (noKeys) "No AI provider has a key" else failures.joinToString("\n") { it.message ?: "" })

/**
 * Tries the providers in their fixed order and returns the first good answer.
 * Skips providers without a key (or without image support when [needsImages]).
 * Rate limits, errors and bad replies move on to the next one.
 */
class AiChain(private val settings: AiSettings) {

    /** Called with each failure as it happens (e.g. to tell the user about a refused key). */
    var onFailure: (AiFailure) -> Unit = {}

    fun categorize(
        groups: List<GroupInfo>,
        ungrouped: List<String>,
        items: List<CatQuestion>,
        allowNewCategory: Boolean,
        allowNewGroup: Boolean,
        needsImages: Boolean = false,
    ): ChainAnswer {
        val user = Categorize.userMessage(groups, ungrouped, items, allowNewCategory, allowNewGroup)
        val asked = items.map { it.id }.toSet()
        val failures = mutableListOf<AiFailure>()
        var anyKey = false
        for (p in Provider.entries) {
            val key = settings.key(p)?.trim().orEmpty()
            if (key.isEmpty()) continue
            if (needsImages && !p.images) continue
            anyKey = true
            try {
                val (text, model) = completeWithModel(p, key, Categorize.SYSTEM, user)
                val parsed = try {
                    Categorize.parseReply(text, asked)
                } catch (e: Exception) {
                    throw AiFailure.BadReply(p, e.message ?: "Could not read the answer")
                }
                if (parsed.isEmpty) throw AiFailure.BadReply(p, "No categories in the answer")
                settings.countUse(p)
                return ChainAnswer(parsed, p, model)
            } catch (f: AiFailure) {
                failures += f
                onFailure(f)
            }
        }
        throw AllProvidersFailed(failures, noKeys = !anyKey)
    }

    /** One tiny request to check a key. Returns the model that answered and its category for a sample. */
    fun test(p: Provider, key: String): Pair<String, String> {
        val user = Categorize.userMessage(
            SEED_GROUPS.map { GroupInfo(it.first, it.second) }, emptyList(),
            listOf(CatQuestion(1, "DETERG LIQ YPE 500ML NEUTRO")), allowNewCategory = true, allowNewGroup = true,
        )
        val (text, model) = completeWithModel(p, key, Categorize.SYSTEM, user)
        val cat = try {
            Categorize.parseReply(text, setOf(1)).items[1]?.let { a -> a.group?.let { "${a.category} (${it})" } ?: a.category }
        } catch (e: Exception) {
            throw AiFailure.BadReply(p, e.message ?: "")
        } ?: throw AiFailure.BadReply(p, "No category in the answer")
        settings.countUse(p)
        return model to cat
    }

    /**
     * Uses the user's model, else the picked one, else the default, else picks from the provider's list.
     * If a default/picked model is gone (404), picks a new one once and retries.
     */
    private fun completeWithModel(p: Provider, key: String, system: String, user: String): Pair<String, String> {
        settings.userModel(p)?.trim()?.ifEmpty { null }?.let { m ->
            return AiClient.complete(p, key, m, system, user) to m
        }
        val first = settings.pickedModel(p) ?: p.defaultModel ?: pick(p, key)
        return try {
            AiClient.complete(p, key, first, system, user) to first
        } catch (e: AiFailure.ModelNotFound) {
            settings.setPickedModel(p, null)
            val again = pick(p, key, exclude = first)
            AiClient.complete(p, key, again, system, user) to again
        }
    }

    private fun pick(p: Provider, key: String, exclude: String? = null): String {
        val ids = AiClient.listModels(p, key).filter { it != exclude }
        val m = AiClient.pickModel(p, ids) ?: throw AiFailure.Unavailable(p, "No suitable model found in the provider's list")
        settings.setPickedModel(p, m)
        return m
    }
}
