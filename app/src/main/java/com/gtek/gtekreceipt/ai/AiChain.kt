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
    /** Whether the AI log should keep the request and reply texts. */
    fun logTexts(): Boolean = false
}

/** One AI call, for the AI log and the counters. */
data class AiLogEntry(
    val at: Long,
    val provider: Provider,
    val model: String?,
    /** "categorize", "chat", "test" */
    val task: String,
    /** Short human detail, e.g. "12 itens". */
    val detail: String?,
    val ok: Boolean,
    val ms: Long,
    val tokensIn: Int?,
    val tokensOut: Int?,
    val error: String?,
    val request: String?,
    val response: String?,
)

data class ChainAnswer(val reply: CatReply, val provider: Provider, val model: String)

/** A validated reply from [AiChain.ask]. */
data class Asked<T>(val value: T, val provider: Provider, val model: String)

/** Every provider with a key failed (or none has a key). */
class AllProvidersFailed(val failures: List<AiFailure>, val noKeys: Boolean) :
    Exception(if (noKeys) "No AI provider has a key" else failures.joinToString("\n") { it.message ?: "" })

/**
 * Tries the providers in their fixed order and returns the first good answer.
 * Skips providers without a key (or without image support when needsImages).
 * Rate limits, errors and replies that fail [ask]'s check move on to the next one.
 * Every attempt is passed to [logger].
 */
class AiChain(private val settings: AiSettings) {

    /** Called with each failure as it happens (e.g. to tell the user about a refused key). */
    var onFailure: (AiFailure) -> Unit = {}

    /** Called after every attempt, good or bad. Runs on the calling (IO) thread. */
    var logger: (AiLogEntry) -> Unit = {}

    /**
     * Sends one request down the chain. [check] turns the reply text into a value, or throws when the reply
     * is unusable (then the next provider is tried).
     */
    fun <T> ask(
        task: String,
        detail: String?,
        system: String,
        user: String,
        needsImages: Boolean = false,
        check: (String) -> T,
    ): Asked<T> {
        val failures = mutableListOf<AiFailure>()
        var anyKey = false
        for (p in Provider.entries) {
            val key = settings.key(p)?.trim().orEmpty()
            if (key.isEmpty()) continue
            if (needsImages && !p.images) continue
            anyKey = true
            try {
                val (value, model) = attempt(p, key, task, detail, system, user, check)
                return Asked(value, p, model)
            } catch (f: AiFailure) {
                failures += f
                onFailure(f)
            }
        }
        throw AllProvidersFailed(failures, noKeys = !anyKey)
    }

    fun categorize(
        groups: List<GroupInfo>,
        ungrouped: List<String>,
        items: List<CatQuestion>,
        allowNewCategory: Boolean,
        allowNewGroup: Boolean,
    ): ChainAnswer {
        val user = Categorize.userMessage(groups, ungrouped, items, allowNewCategory, allowNewGroup)
        val asked = items.map { it.id }.toSet()
        val detail = if (items.isEmpty()) "${ungrouped.size} grupos" else "${items.size} itens"
        val a = ask("categorize", detail, Categorize.SYSTEM, user) { text ->
            val parsed = Categorize.parseReply(text, asked)
            if (parsed.isEmpty) throw IllegalArgumentException("No categories in the answer")
            parsed
        }
        return ChainAnswer(a.value, a.provider, a.model)
    }

    /** One tiny request to check a key. Returns the model that answered and its category for a sample. */
    fun test(p: Provider, key: String): Pair<String, String> {
        val user = Categorize.userMessage(
            SEED_GROUPS.map { GroupInfo(it.first, it.second) }, emptyList(),
            listOf(CatQuestion(1, "DETERG LIQ YPE 500ML NEUTRO")), allowNewCategory = true, allowNewGroup = true,
        )
        val (cat, model) = attempt(p, key, "test", null, Categorize.SYSTEM, user) { text ->
            Categorize.parseReply(text, setOf(1)).items[1]?.let { a -> a.group?.let { "${a.category} (${it})" } ?: a.category }
                ?: throw IllegalArgumentException("No category in the answer")
        }
        return model to cat
    }

    /** One provider, one request, logged. Returns the checked value and the model used. */
    private fun <T> attempt(
        p: Provider,
        key: String,
        task: String,
        detail: String?,
        system: String,
        user: String,
        check: (String) -> T,
    ): Pair<T, String> {
        val started = System.currentTimeMillis()
        var model: String? = null
        var reply: AiText? = null
        try {
            val (r, m) = completeWithModel(p, key, system, user) { model = it }
            reply = r
            model = m
            val value = try {
                check(r.text)
            } catch (e: AiFailure) {
                throw e
            } catch (e: Exception) {
                throw AiFailure.BadReply(p, e.message ?: "Could not read the answer")
            }
            settings.countUse(p)
            log(p, model, task, detail, true, started, reply, null, user)
            return value to m
        } catch (f: AiFailure) {
            log(p, model, task, detail, false, started, reply, f.message, user)
            throw f
        } catch (e: Exception) {
            val f = AiFailure.Unavailable(p, "${e.javaClass.simpleName}: ${e.message}")
            log(p, model, task, detail, false, started, reply, f.message, user)
            throw f
        }
    }

    private fun log(
        p: Provider, model: String?, task: String, detail: String?, ok: Boolean, started: Long,
        reply: AiText?, error: String?, request: String,
    ) {
        val texts = settings.logTexts()
        try {
            logger(
                AiLogEntry(
                    at = started, provider = p, model = model, task = task, detail = detail, ok = ok,
                    ms = System.currentTimeMillis() - started,
                    tokensIn = reply?.tokensIn, tokensOut = reply?.tokensOut, error = error,
                    request = if (texts) request.take(20_000) else null,
                    response = if (texts) reply?.text?.take(20_000) else null,
                )
            )
        } catch (_: Exception) {
            // Logging must never break the request.
        }
    }

    /**
     * Uses the user's model, else the picked one, else the default, else picks from the provider's list.
     * If a default/picked model is gone (404), picks a new one once and retries.
     */
    private fun completeWithModel(
        p: Provider, key: String, system: String, user: String, onModel: (String) -> Unit,
    ): Pair<AiText, String> {
        settings.userModel(p)?.trim()?.ifEmpty { null }?.let { m ->
            onModel(m)
            return AiClient.complete(p, key, m, system, user) to m
        }
        val first = settings.pickedModel(p) ?: p.defaultModel ?: pick(p, key)
        onModel(first)
        return try {
            AiClient.complete(p, key, first, system, user) to first
        } catch (e: AiFailure.ModelNotFound) {
            settings.setPickedModel(p, null)
            val again = pick(p, key, exclude = first)
            onModel(again)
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
