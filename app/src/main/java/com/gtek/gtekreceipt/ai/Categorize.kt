package com.gtek.gtekreceipt.ai

import java.text.Normalizer

/** The first categories in a new database (Portuguese, shared by all ledgers). */
val SEED_CATEGORIES = listOf(
    "Alimentos", "Bebidas", "Hortifruti", "Carnes", "Padaria", "Laticínios",
    "Limpeza", "Higiene", "Casa", "Pet", "Farmácia", "Outros",
)

/** One product name to categorise. [id] only links the answer back to the question. */
data class CatQuestion(val id: Int, val name: String)

/**
 * The text of the categorisation request and the rules for its answer.
 * Pure Kotlin so it is unit-tested; the providers only move these strings over the network.
 */
object Categorize {

    /** Above this many categories the AI must use an existing one (keeps reports readable). */
    const val MAX_CATEGORIES = 40

    /** Product names per request. A receipt usually fits in one. */
    const val BATCH = 40

    val SYSTEM = """
        Você classifica itens de cupons fiscais brasileiros (supermercado, farmácia, posto etc.) em categorias de gastos.
        Regras:
        - Use uma categoria da lista "categorias" sempre que alguma servir.
        - Só crie uma categoria nova se nenhuma da lista servir. Nome novo: curto (1 ou 2 palavras), em português, geral (ex.: "Combustível", "Papelaria"), com a primeira letra maiúscula.
        - Os nomes dos itens vêm abreviados como no cupom (ex.: "LAVA ROUPAS LIQ OMO 3L" é Limpeza, "BISC MAIZENA" é Alimentos).
        - Se não souber, use "Outros".
        - Responda SOMENTE com JSON neste formato: {"itens":[{"id":1,"categoria":"Limpeza"}]}, um objeto por item, com o mesmo id.
    """.trimIndent()

    /** The user message: current categories plus the items. */
    fun userMessage(categories: List<String>, items: List<CatQuestion>, allowNew: Boolean): String {
        val body = linkedMapOf<String, Any?>(
            "categorias" to categories,
            "itens" to items.map { mapOf("id" to it.id, "nome" to it.name) },
        )
        if (!allowNew) body["observacao"] = "Não crie categorias novas: use apenas as da lista."
        return Json.write(body)
    }

    /** Reads the reply into id → category name. Ignores ids that weren't asked and empty names. */
    fun parseReply(reply: String, askedIds: Set<Int>): Map<Int, String> {
        val root = Json.parseObjectIn(reply)
        val list = root.arr("itens") ?: root.arr("items") ?: throw IllegalArgumentException("The reply has no \"itens\" list")
        val out = LinkedHashMap<Int, String>()
        for (e in list) {
            val id = e.num("id")?.toInt() ?: (e as? Map<*, *>)?.get("id")?.toString()?.toIntOrNull() ?: continue
            val name = e.str("categoria") ?: e.str("category") ?: continue
            val clean = cleanName(name) ?: continue
            if (id in askedIds) out[id] = clean
        }
        return out
    }

    /** "  produtos  de LIMPEZA " → "Produtos de limpeza". Null when nothing is left. */
    fun cleanName(raw: String): String? {
        val s = raw.replace(Regex("[\"{}\\[\\]]"), "").replace(Regex("\\s+"), " ").trim().take(30)
        if (s.isEmpty()) return null
        return s.lowercase().replaceFirstChar { it.uppercase() }
    }

    /** For spotting duplicates: lower case, no accents, single spaces. "Laticínios" == "laticinios". */
    fun fold(name: String): String =
        stripAccents(name).lowercase().replace(Regex("\\s+"), " ").trim()

    /**
     * The key a product is remembered by: "Lava Roupas  Líq. OMO 3L" → "LAVA ROUPAS LIQ. OMO 3L".
     * The same key in any ledger gets the same category.
     */
    fun productKey(name: String): String =
        stripAccents(name).uppercase().replace(Regex("\\s+"), " ").trim()

    private fun stripAccents(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
}
