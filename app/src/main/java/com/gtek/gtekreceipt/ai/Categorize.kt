package com.gtek.gtekreceipt.ai

import java.text.Normalizer

/** The first categories in a new database (Portuguese, shared by all ledgers). */
val SEED_CATEGORIES = listOf(
    "Mercearia", "Bebidas", "Hortifruti", "Carnes", "Padaria", "Laticínios",
    "Limpeza", "Higiene", "Casa", "Pet", "Farmácia", "Outros",
)

/** The first groups and which seed categories go in each. */
val SEED_GROUPS: List<Pair<String, List<String>>> = listOf(
    "Alimentação" to listOf("Mercearia", "Hortifruti", "Carnes", "Padaria", "Laticínios", "Bebidas"),
    "Casa" to listOf("Limpeza", "Casa"),
    "Cuidados pessoais" to listOf("Higiene", "Farmácia"),
    "Pet" to listOf("Pet"),
    "Outros" to listOf("Outros"),
)

/** One product name to categorise. [id] only links the answer back to the question. */
data class CatQuestion(val id: Int, val name: String)

/** A group and the names of its categories, as sent to the AI. */
data class GroupInfo(val name: String, val categories: List<String>)

/** The AI's category for one item, and the group it gave (used when the category is new or has no group). */
data class CatAnswer(val category: String, val group: String?)

/** A parsed reply: answers by item id, plus groups for categories that had none (category → group). */
data class CatReply(val items: Map<Int, CatAnswer>, val groupOf: Map<String, String>) {
    val isEmpty get() = items.isEmpty() && groupOf.isEmpty()
}

/**
 * The text of the categorisation request and the rules for its answer.
 * Pure Kotlin so it is unit-tested; the providers only move these strings over the network.
 */
object Categorize {

    /** Above this many categories the AI must use an existing one (keeps reports readable). */
    const val MAX_CATEGORIES = 40

    /** Above this many groups the AI must use an existing group. */
    const val MAX_GROUPS = 10

    /** Product names per request. A receipt usually fits in one. */
    const val BATCH = 40

    val SYSTEM = """
        Você classifica itens de cupons fiscais brasileiros (supermercado, farmácia, posto etc.) em categorias de gastos.
        As categorias ficam dentro de grupos (ex.: grupo "Alimentação" tem "Carnes", "Hortifruti"...).
        Regras:
        - Para cada item, escolha uma categoria existente (de qualquer grupo) sempre que alguma servir.
        - Só crie uma categoria nova se nenhuma servir. Nome novo: curto (1 ou 2 palavras), em português, geral (ex.: "Combustível", "Papelaria"), com a primeira letra maiúscula.
        - Em cada item, informe também o "grupo" da categoria. Para categoria nova, use um grupo existente se algum servir; só crie um grupo novo (nome amplo, ex.: "Transporte", "Saúde", "Lazer") se nenhum servir.
        - Para cada nome em "categorias_sem_grupo", diga em qual grupo ele fica, na lista "categorias" da resposta.
        - Os nomes dos itens vêm abreviados como no cupom (ex.: "LAVA ROUPAS LIQ OMO 3L" é Limpeza, "BISC MAIZENA" é Mercearia).
        - Se não souber, use a categoria "Outros".
        - Responda SOMENTE com JSON neste formato:
          {"itens":[{"id":1,"categoria":"Carnes","grupo":"Alimentação"}],"categorias":[{"categoria":"Papelaria","grupo":"Casa"}]}
          Um objeto por item, com o mesmo id. "categorias" pode ser [] quando não houver categorias sem grupo.
    """.trimIndent()

    /** The user message: groups with their categories, categories without a group, and the items. */
    fun userMessage(
        groups: List<GroupInfo>,
        ungrouped: List<String>,
        items: List<CatQuestion>,
        allowNewCategory: Boolean,
        allowNewGroup: Boolean,
    ): String {
        val body = linkedMapOf<String, Any?>(
            "grupos" to groups.map { mapOf("grupo" to it.name, "categorias" to it.categories) },
            "categorias_sem_grupo" to ungrouped,
            "itens" to items.map { mapOf("id" to it.id, "nome" to it.name) },
        )
        val notes = buildList {
            if (!allowNewCategory) add("Não crie categorias novas: use apenas as existentes.")
            if (!allowNewGroup) add("Não crie grupos novos: use apenas os existentes.")
        }
        if (notes.isNotEmpty()) body["observacao"] = notes.joinToString(" ")
        return Json.write(body)
    }

    /** Reads the reply. Ignores ids that weren't asked and empty names. */
    fun parseReply(reply: String, askedIds: Set<Int>): CatReply {
        val root = Json.parseObjectIn(reply)
        val list = root.arr("itens") ?: root.arr("items")
        if (list == null && askedIds.isNotEmpty()) throw IllegalArgumentException("The reply has no \"itens\" list")
        val items = LinkedHashMap<Int, CatAnswer>()
        for (e in list.orEmpty()) {
            val id = e.num("id")?.toInt() ?: (e as? Map<*, *>)?.get("id")?.toString()?.toIntOrNull() ?: continue
            val name = cleanName(e.str("categoria") ?: e.str("category") ?: continue) ?: continue
            val group = (e.str("grupo") ?: e.str("group"))?.let { cleanName(it) }
            if (id in askedIds) items[id] = CatAnswer(name, group)
        }
        val groupOf = LinkedHashMap<String, String>()
        for (e in (root.arr("categorias") ?: root.arr("categories")).orEmpty()) {
            val c = cleanName(e.str("categoria") ?: e.str("category") ?: continue) ?: continue
            val g = cleanName(e.str("grupo") ?: e.str("group") ?: continue) ?: continue
            groupOf[c] = g
        }
        return CatReply(items, groupOf)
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
