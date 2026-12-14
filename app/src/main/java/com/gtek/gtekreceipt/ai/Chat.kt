package com.gtek.gtekreceipt.ai

/** How an answer is shown. The numbers always come from the query result, never from the AI. */
enum class Display { NUMBER, TABLE, BARS, LINE, PIE, OPEN, NONE }

/** Screens an answer can open, with their filters. */
enum class OpenScreen { CATEGORY, GROUP, STORE, PAYMENT, PRODUCT, UNCATEGORISED }

/** "Open the Limpeza items for November": [name] = category/group/store/payment/product; dates "YYYY-MM-DD". */
data class OpenAction(val screen: OpenScreen, val name: String?, val from: String?, val to: String?)

/** Step 1 of an answer: what to query and how to show it. */
data class ChatPlan(
    val sql: String?,
    val display: Display,
    val labelColumn: String?,
    val valueColumn: String?,
    val open: OpenAction?,
    val how: String?,
    /** Answer for questions that need no data (e.g. "oi", "o que você faz?"). */
    val direct: String?,
)

/** Step 2: the words. */
data class ChatWords(val text: String, val suggestions: List<String>)

/** Query result: column names and rows (values are String, Long, Double or null). */
data class QueryResult(val columns: List<String>, val rows: List<List<Any?>>)

/** Everything an assistant message shows. Stored as JSON with the message. */
data class ChatPayload(
    val text: String,
    val display: Display = Display.NONE,
    val columns: List<String> = emptyList(),
    val rows: List<List<Any?>> = emptyList(),
    val labelColumn: String? = null,
    val valueColumn: String? = null,
    val open: OpenAction? = null,
    val how: String? = null,
    val suggestions: List<String> = emptyList(),
    /** True when the result has more rows than were kept. */
    val truncated: Boolean = false,
    /** Set when the question couldn't be answered. */
    val error: String? = null,
) {
    fun toJson(): String = Json.write(
        linkedMapOf(
            "text" to text, "display" to display.name, "columns" to columns, "rows" to rows,
            "label" to labelColumn, "value" to valueColumn,
            "open" to open?.let { mapOf("screen" to it.screen.name, "name" to it.name, "from" to it.from, "to" to it.to) },
            "how" to how, "suggestions" to suggestions, "truncated" to truncated, "error" to error,
        )
    )

    companion object {
        fun fromJson(s: String): ChatPayload {
            val r = Json.parse(s)
            @Suppress("UNCHECKED_CAST")
            return ChatPayload(
                text = r.str("text").orEmpty(),
                display = enumValues<Display>().firstOrNull { it.name == r.str("display") } ?: Display.NONE,
                columns = r.arr("columns").orEmpty().map { it?.toString().orEmpty() },
                rows = r.arr("rows").orEmpty().map { (it as? List<Any?>).orEmpty() },
                labelColumn = r.str("label"),
                valueColumn = r.str("value"),
                open = r.obj("open")?.let { o ->
                    enumValues<OpenScreen>().firstOrNull { it.name == o.str("screen") }?.let { OpenAction(it, o.str("name"), o.str("from"), o.str("to")) }
                },
                how = r.str("how"),
                suggestions = r.arr("suggestions").orEmpty().mapNotNull { it as? String },
                truncated = (r as? Map<*, *>)?.get("truncated") == true,
                error = r.str("error"),
            )
        }
    }
}

/** One earlier question/answer, sent as context for follow-ups ("e em outubro?"). */
data class ChatTurn(val question: String, val answer: String)

/**
 * The texts of the two chat requests and the rules for reading their replies. Pure Kotlin, unit-tested.
 * Step 1 (plan): the AI writes a read-only SQL query over two views and says how to show it.
 * Step 2 (words): the AI gets the small result and writes the answer in plain words.
 */
object ChatPrompts {

    /** The two views the AI can query (already limited to the current ledger by the app). */
    val SCHEMA = """
        Tabela recibos (um por cupom):
          recibo_id INTEGER, data TEXT 'AAAA-MM-DD HH:MM:SS' (horário de Brasília), dia TEXT 'AAAA-MM-DD', mes TEXT 'AAAA-MM', ano TEXT 'AAAA',
          loja TEXT (pode ser NULL), cnpj TEXT, total REAL (R$), desconto REAL, tributos REAL, itens INTEGER (qtd. de itens),
          pagamento TEXT (ex.: 'Pagamento Instantâneo (PIX)', 'Cartão de Crédito'), situacao TEXT ('VERIFIED','CHECKED','UNVERIFIED')
        Tabela itens (uma linha por item de cupom):
          item_id INTEGER, recibo_id INTEGER, data TEXT, dia TEXT, mes TEXT, ano TEXT, loja TEXT, cnpj TEXT,
          produto TEXT (nome como no cupom, MAIÚSCULAS abreviadas, ex.: 'COX SCX DORSO GUIBON'), codigo TEXT,
          quantidade REAL, unidade TEXT ('UN','KG',...), preco_unitario REAL (R$ por unidade/kg), total REAL (R$ do item),
          categoria TEXT (pode ser NULL), grupo TEXT (pode ser NULL), pagamento TEXT
    """.trimIndent()

    val SYSTEM_PLAN = """
        Você ajuda a pessoa a entender os gastos dela a partir dos cupons fiscais salvos no app.
        Você NÃO vê os dados. Escreva UMA consulta SQLite (somente SELECT, ou WITH ... SELECT) sobre as tabelas abaixo; o app executa e mostra o resultado.

        $SCHEMA

        Regras da consulta:
        - Use só as tabelas recibos e itens. Nada de INSERT/UPDATE/DELETE/PRAGMA/ATTACH. Uma única consulta, sem ';'.
        - Datas: compare com dia (ex.: dia BETWEEN '2026-11-01' AND '2026-11-30') ou mes ('2026-11'). "Hoje" é informado na mensagem.
        - Para produtos, use LIKE com partes do nome em maiúsculas sem acento (ex.: produto LIKE '%FRANGO%'), pois os nomes vêm abreviados.
        - Categorias e grupos: use os nomes exatos da lista enviada.
        - Dê nomes claros às colunas em português (ex.: AS total, AS mes, AS loja). Arredonde valores em R$ com ROUND(x, 2).
        - Ordene de forma útil e limite listas a no máximo 50 linhas.
        - Ao listar recibos, inclua a coluna recibo_id.

        Como mostrar ("exibir"):
        - "numero": um único valor (uma linha, uma coluna principal).
        - "tabela": lista de linhas.
        - "barras": comparar grupos/meses; informe "rotulo" (coluna do nome) e "valor" (coluna numérica).
        - "linha": evolução no tempo (ex.: preço por mês); "rotulo" = coluna de data, "valor" = coluna numérica.
        - "pizza": partes de um todo; "rotulo" e "valor".
        - "abrir": quando a pessoa quer ver/listar itens de uma categoria, grupo, loja, forma de pagamento, produto ou itens sem categoria.
          Informe "abrir": {"tela": "categoria|grupo|loja|pagamento|produto|sem_categoria", "nome": "...", "de": "AAAA-MM-DD", "ate": "AAAA-MM-DD"}
          e ainda uma consulta que resuma (ex.: total e quantidade).
        - Se a pergunta não precisa de dados (cumprimento, ajuda), não escreva SQL e responda em "resposta".

        Responda SOMENTE com JSON:
        {"sql":"SELECT ...","exibir":"numero","rotulo":null,"valor":"total","abrir":null,"como":"Somei o total dos itens da categoria Carnes em novembro.","resposta":null}
        "como" explica em uma frase simples, no idioma da pergunta, o que a consulta faz.
    """.trimIndent()

    val SYSTEM_WORDS = """
        Você responde perguntas sobre gastos usando SOMENTE o resultado de consulta enviado. Não invente números.
        - Responda no idioma da pergunta, em no máximo 3 frases curtas e diretas.
        - Valores em reais no formato brasileiro (R$ 1.234,56). Datas de forma natural (ex.: "novembro de 2026").
        - Se o resultado estiver vazio, diga que não encontrou dados para isso e sugira outra forma de perguntar.
        - O resultado também aparece em tela (gráfico/tabela), então não repita todas as linhas: destaque o principal.
        - Sugira até 3 perguntas de continuação curtas, no idioma da pergunta.
        Responda SOMENTE com JSON: {"texto":"...","sugestoes":["...","..."]}
    """.trimIndent()

    fun planMessage(
        question: String,
        today: String,
        categoriesByGroup: Map<String, List<String>>,
        history: List<ChatTurn>,
        previousSql: String? = null,
        previousError: String? = null,
    ): String {
        val body = linkedMapOf<String, Any?>(
            "hoje" to today,
            "grupos_e_categorias" to categoriesByGroup.map { (g, cs) -> mapOf("grupo" to g, "categorias" to cs) },
            "conversa_anterior" to history.takeLast(3).map { mapOf("pergunta" to it.question, "resposta" to it.answer) },
            "pergunta" to question,
        )
        if (previousError != null) {
            body["erro_da_consulta_anterior"] = mapOf("sql" to previousSql, "erro" to previousError.take(500))
            body["instrucao"] = "A consulta anterior deu erro. Corrija e envie outra."
        }
        return Json.write(body)
    }

    fun wordsMessage(question: String, plan: ChatPlan, result: QueryResult, history: List<ChatTurn>): String = Json.write(
        linkedMapOf(
            "conversa_anterior" to history.takeLast(3).map { mapOf("pergunta" to it.question, "resposta" to it.answer) },
            "pergunta" to question,
            "o_que_a_consulta_faz" to plan.how,
            "colunas" to result.columns,
            "linhas" to result.rows.take(50),
            "total_de_linhas" to result.rows.size,
        )
    )

    fun parsePlan(reply: String): ChatPlan {
        val r = Json.parseObjectIn(reply)
        val sql = r.str("sql")?.trim()?.ifEmpty { null }
        val direct = r.str("resposta")?.trim()?.ifEmpty { null }
        if (sql == null && direct == null) throw IllegalArgumentException("The plan has neither SQL nor an answer")
        val display = when (r.str("exibir")?.lowercase()?.trim()) {
            "numero", "número", "number" -> Display.NUMBER
            "tabela", "table" -> Display.TABLE
            "barras", "barra", "bars", "bar" -> Display.BARS
            "linha", "line" -> Display.LINE
            "pizza", "rosca", "pie", "donut" -> Display.PIE
            "abrir", "open" -> Display.OPEN
            else -> if (sql == null) Display.NONE else Display.TABLE
        }
        val open = r.obj("abrir")?.let { o ->
            val screen = when (o.str("tela")?.lowercase()?.trim()) {
                "categoria" -> OpenScreen.CATEGORY
                "grupo" -> OpenScreen.GROUP
                "loja" -> OpenScreen.STORE
                "pagamento" -> OpenScreen.PAYMENT
                "produto" -> OpenScreen.PRODUCT
                "sem_categoria", "sem categoria" -> OpenScreen.UNCATEGORISED
                else -> null
            }
            screen?.let { OpenAction(it, o.str("nome"), date(o.str("de")), date(o.str("ate"))) }
        }
        return ChatPlan(
            sql = sql,
            display = if (display == Display.OPEN && open == null) Display.TABLE else display,
            labelColumn = r.str("rotulo"),
            valueColumn = r.str("valor"),
            open = open,
            how = r.str("como")?.trim()?.ifEmpty { null },
            direct = direct,
        )
    }

    fun parseWords(reply: String): ChatWords {
        val r = Json.parseObjectIn(reply)
        val text = r.str("texto")?.trim()?.ifEmpty { null } ?: r.str("text")?.trim()?.ifEmpty { null }
            ?: throw IllegalArgumentException("The answer has no text")
        val sug = (r.arr("sugestoes") ?: r.arr("suggestions")).orEmpty().mapNotNull { (it as? String)?.trim()?.ifEmpty { null } }.take(3)
        return ChatWords(text, sug)
    }

    private fun date(s: String?) = s?.trim()?.takeIf { Regex("\\d{4}-\\d{2}-\\d{2}").matches(it) }
}

/** Keeps the AI's SQL to one read-only SELECT. The app also runs it on a read-only connection with a row limit. */
object SqlGuard {
    const val MAX_ROWS = 200

    private val FORBIDDEN = Regex(
        "\\b(insert|update|delete|drop|create|alter|attach|detach|pragma|vacuum|reindex|analyze|begin|commit|rollback|savepoint|release|trigger)\\b|\\breplace\\s+into\\b",
        RegexOption.IGNORE_CASE,
    )

    /** Returns the query wrapped with a row limit, or throws with a reason the AI can fix. */
    fun check(sql: String): String {
        var s = sql.trim().removePrefix("```sql").removePrefix("```").removeSuffix("```").trim()
        while (s.endsWith(";")) s = s.dropLast(1).trim()
        if (s.isEmpty()) throw IllegalArgumentException("Empty query")
        if (";" in s) throw IllegalArgumentException("Only one statement is allowed (no ';')")
        if ("--" in s || "/*" in s) throw IllegalArgumentException("Comments are not allowed")
        val lower = s.lowercase()
        if (!lower.startsWith("select") && !lower.startsWith("with")) throw IllegalArgumentException("Only SELECT queries are allowed")
        FORBIDDEN.find(s.replace(Regex("'[^']*'"), "''"))?.let { throw IllegalArgumentException("Not allowed in a query: ${it.value}") }
        return "SELECT * FROM ($s) LIMIT ${MAX_ROWS + 1}"
    }
}
