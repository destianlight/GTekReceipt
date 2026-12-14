package com.gtek.gtekreceipt.ai

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The AI providers, in the fixed order they are tried. A provider with no key is skipped.
 * [defaultModel] null = ask the provider for its model list and pick one (see [AiClient.pickModel]).
 */
enum class Provider(
    val title: String,
    val paid: Boolean,
    val images: Boolean,
    val defaultModel: String?,
    val keyHint: String,
    val keyPage: String,
) {
    GEMINI("Google Gemini", paid = false, images = true, defaultModel = "gemini-3.1-flash-lite", keyHint = "AIza…", keyPage = "aistudio.google.com"),
    // "openrouter/free" routes to a free model that fits the request (incl. images / JSON output).
    OPENROUTER("OpenRouter", paid = false, images = true, defaultModel = "openrouter/free", keyHint = "sk-or-v1-…", keyPage = "openrouter.ai/keys"),
    DEEPSEEK("DeepSeek", paid = true, images = true, defaultModel = "deepseek-flash", keyHint = "sk-…", keyPage = "platform.deepseek.com"),
    CLAUDE("Anthropic Claude", paid = true, images = true, defaultModel = null, keyHint = "sk-ant-…", keyPage = "console.anthropic.com"),
    OPENAI("OpenAI", paid = true, images = true, defaultModel = null, keyHint = "sk-…", keyPage = "platform.openai.com"),
    GROQ("Groq", paid = true, images = false, defaultModel = "openai/gpt-oss-120b", keyHint = "gsk_…", keyPage = "console.groq.com"),
}

/** Why a provider couldn't answer. Everything except [InvalidKey] just moves on to the next provider. */
sealed class AiFailure(message: String, val provider: Provider) : Exception(message) {
    class InvalidKey(p: Provider, detail: String) : AiFailure("${p.title}: the API key was refused. $detail", p)
    class ModelNotFound(p: Provider, detail: String) : AiFailure("${p.title}: model not found. $detail", p)
    class Unavailable(p: Provider, detail: String) : AiFailure("${p.title}: $detail", p)
    class BadReply(p: Provider, detail: String) : AiFailure("${p.title}: unexpected reply. $detail", p)
}

/** A provider's text reply and the tokens it reported (null when the provider didn't say). */
data class AiText(val text: String, val tokensIn: Int?, val tokensOut: Int?)

/** Plain HTTPS calls to each provider. Blocking: call from Dispatchers.IO. */
object AiClient {

    private const val TIMEOUT_MS = 45_000

    /** Sends one system + user message and returns the model's text reply. */
    fun complete(p: Provider, key: String, model: String, system: String, user: String): AiText = when (p) {
        Provider.GEMINI -> {
            val body = mapOf(
                "systemInstruction" to mapOf("parts" to listOf(mapOf("text" to system))),
                "contents" to listOf(mapOf("role" to "user", "parts" to listOf(mapOf("text" to user)))),
                "generationConfig" to mapOf("responseMimeType" to "application/json", "temperature" to 0),
            )
            val root = post(
                p, "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent",
                mapOf("x-goog-api-key" to key), Json.write(body),
            )
            val parts = root.arr("candidates")?.firstOrNull().obj("content").arr("parts")
                ?: throw AiFailure.BadReply(p, "No candidates (the request may have been blocked).")
            val text = parts.mapNotNull { it.str("text") }.joinToString("").ifEmpty { throw AiFailure.BadReply(p, "Empty answer") }
            val usage = root.obj("usageMetadata")
            AiText(text, usage.num("promptTokenCount")?.toInt(), usage.num("candidatesTokenCount")?.toInt())
        }
        Provider.CLAUDE -> {
            val body = mapOf(
                "model" to model,
                "max_tokens" to 4096,
                "system" to system,
                "messages" to listOf(mapOf("role" to "user", "content" to user)),
            )
            val root = post(
                p, "https://api.anthropic.com/v1/messages",
                mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"), Json.write(body),
            )
            val text = root.arr("content")?.filter { it.str("type") == "text" }?.mapNotNull { it.str("text") }?.joinToString("")
                ?.ifEmpty { null } ?: throw AiFailure.BadReply(p, "Empty answer")
            val usage = root.obj("usage")
            AiText(text, usage.num("input_tokens")?.toInt(), usage.num("output_tokens")?.toInt())
        }
        else -> {
            // OpenAI-style chat completions: OpenRouter, Groq, DeepSeek, OpenAI.
            val body = linkedMapOf<String, Any?>(
                "model" to model,
                "messages" to listOf(
                    mapOf("role" to "system", "content" to system),
                    mapOf("role" to "user", "content" to user),
                ),
                "response_format" to mapOf("type" to "json_object"),
            )
            // Newer OpenAI models only accept the default temperature.
            if (p != Provider.OPENAI) body["temperature"] = 0
            val headers = mutableMapOf("Authorization" to "Bearer $key")
            // OpenRouter's optional app identification.
            if (p == Provider.OPENROUTER) headers["X-Title"] = "GTek-Recibo"
            val root = post(p, baseUrl(p) + "/chat/completions", headers, Json.write(body))
            val text = root.arr("choices")?.firstOrNull().obj("message").str("content")?.ifEmpty { null }
                ?: throw AiFailure.BadReply(p, "Empty answer")
            val usage = root.obj("usage")
            AiText(text, usage.num("prompt_tokens")?.toInt(), usage.num("completion_tokens")?.toInt())
        }
    }

    /** Model ids the key can use (used when there's no default model, or the default is gone). */
    fun listModels(p: Provider, key: String): List<String> = when (p) {
        Provider.GEMINI -> get(p, "https://generativelanguage.googleapis.com/v1beta/models?pageSize=200", mapOf("x-goog-api-key" to key))
            .arr("models").orEmpty()
            .filter { m -> (m as? Map<*, *>)?.get("supportedGenerationMethods").let { it is List<*> && "generateContent" in it } }
            .mapNotNull { it.str("name")?.removePrefix("models/") }
        Provider.CLAUDE -> get(p, "https://api.anthropic.com/v1/models?limit=100", mapOf("x-api-key" to key, "anthropic-version" to "2023-06-01"))
            .arr("data").orEmpty().mapNotNull { it.str("id") }
        else -> get(p, baseUrl(p) + "/models", mapOf("Authorization" to "Bearer $key"))
            .arr("data").orEmpty().mapNotNull { it.str("id") }
    }

    /** Picks a cheap, fast model from the provider's list. */
    fun pickModel(p: Provider, ids: List<String>): String? {
        fun version(id: String) = Regex("(\\d+(?:\\.\\d+)?)").find(id)?.value?.toDoubleOrNull() ?: 0.0
        val bad = Regex("preview|exp|tts|image|audio|realtime|live|embed|transcribe|search|vision|guard|whisper|instruct|codex", RegexOption.IGNORE_CASE)
        return when (p) {
            Provider.GEMINI -> ids.filter { "flash-lite" in it && !bad.containsMatchIn(it) }.maxByOrNull { version(it) }
                ?: ids.filter { "flash" in it && !bad.containsMatchIn(it) }.maxByOrNull { version(it) }
            // The list is newest first.
            Provider.CLAUDE -> ids.firstOrNull { "haiku" in it } ?: ids.firstOrNull()
            Provider.OPENAI -> ids.filter { Regex("^gpt-\\d+(\\.\\d+)?o?-mini$").matches(it) }.maxByOrNull { version(it) }
                ?: ids.firstOrNull { it.startsWith("gpt-") && "mini" in it && !bad.containsMatchIn(it) }
            Provider.OPENROUTER -> ids.firstOrNull { it == "openrouter/free" } ?: ids.firstOrNull { it.endsWith(":free") && !bad.containsMatchIn(it) }
            Provider.GROQ -> ids.firstOrNull { "gpt-oss-120b" in it } ?: ids.firstOrNull { "70b" in it && !bad.containsMatchIn(it) }
                ?: ids.firstOrNull { !bad.containsMatchIn(it) }
            Provider.DEEPSEEK -> ids.firstOrNull { it == "deepseek-flash" } ?: ids.firstOrNull { "flash" in it }
                ?: ids.firstOrNull { "chat" in it } ?: ids.firstOrNull()
        }
    }

    private fun baseUrl(p: Provider) = when (p) {
        Provider.OPENROUTER -> "https://openrouter.ai/api/v1"
        Provider.GROQ -> "https://api.groq.com/openai/v1"
        Provider.DEEPSEEK -> "https://api.deepseek.com"
        Provider.OPENAI -> "https://api.openai.com/v1"
        else -> throw IllegalArgumentException("$p doesn't use the OpenAI format")
    }

    private fun post(p: Provider, url: String, headers: Map<String, String>, body: String) = call(p, "POST", url, headers, body)
    private fun get(p: Provider, url: String, headers: Map<String, String>) = call(p, "GET", url, headers, null)

    private fun call(p: Provider, method: String, url: String, headers: Map<String, String>, body: String?): Any? {
        val conn = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                setRequestProperty("Accept", "application/json")
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
            }
        } catch (e: IOException) {
            throw AiFailure.Unavailable(p, "No connection (${e.javaClass.simpleName}: ${e.message})")
        }
        try {
            val code = try { conn.responseCode } catch (e: IOException) {
                throw AiFailure.Unavailable(p, "No answer (${e.javaClass.simpleName}: ${e.message})")
            }
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code in 200..299) {
                return try { Json.parse(text) } catch (e: Exception) { throw AiFailure.BadReply(p, "Not JSON: ${text.take(200)}") }
            }
            val detail = "HTTP $code ${text.take(300)}"
            throw when {
                code == 401 || code == 403 -> AiFailure.InvalidKey(p, detail)
                code == 400 && Regex("API[ _]?KEY", RegexOption.IGNORE_CASE).containsMatchIn(text) -> AiFailure.InvalidKey(p, detail)
                code == 404 -> AiFailure.ModelNotFound(p, detail)
                // Some providers say "model not found" with 400.
                code == 400 && Regex("model", RegexOption.IGNORE_CASE).containsMatchIn(text) &&
                    Regex("not (found|exist|supported)|does not exist|invalid model|unknown model", RegexOption.IGNORE_CASE).containsMatchIn(text) ->
                    AiFailure.ModelNotFound(p, detail)
                // 402: out of credit on a paid provider; 429: rate limit; 5xx: provider trouble.
                else -> AiFailure.Unavailable(p, detail)
            }
        } finally {
            conn.disconnect()
        }
    }
}
