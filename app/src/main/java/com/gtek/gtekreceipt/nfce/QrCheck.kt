package com.gtek.gtekreceipt.nfce

import java.net.URLDecoder

/** Why a QR code can't be used (yet). The UI turns each into a message in the phone's language. */
enum class QrProblem { NOT_A_LINK, NO_ACCESS_KEY, BAD_CHECK_DIGIT, NOT_NFCE, TEST_RECEIPT, STATE_NOT_SUPPORTED }

/** What the QR text alone tells us, before opening the SEFAZ page. Pure Kotlin so it can be unit-tested. */
data class QrCheck(
    val raw: String,
    val url: String?,
    val accessKey: String?,
    /** Two-letter state, e.g. "RJ". */
    val state: String?,
    val problem: QrProblem?,
) {
    val ok get() = problem == null

    companion object {
        /** States this version can read. */
        val SUPPORTED_STATES = setOf("RJ")

        private val UF = mapOf(
            "11" to "RO", "12" to "AC", "13" to "AM", "14" to "RR", "15" to "PA", "16" to "AP", "17" to "TO",
            "21" to "MA", "22" to "PI", "23" to "CE", "24" to "RN", "25" to "PB", "26" to "PE", "27" to "AL",
            "28" to "SE", "29" to "BA", "31" to "MG", "32" to "ES", "33" to "RJ", "35" to "SP", "41" to "PR",
            "42" to "SC", "43" to "RS", "50" to "MS", "51" to "MT", "52" to "GO", "53" to "DF",
        )

        fun of(text: String): QrCheck {
            val raw = text.trim()
            if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(raw)) {
                return QrCheck(raw, null, null, null, QrProblem.NOT_A_LINK)
            }
            val query = query(raw)
            var environment: String? = null
            var key: String? = null
            val p = query["p"]
            if (p != null) {
                // QR v2/v3: p=<key>|<version>|<environment>|...
                val parts = p.split('|')
                key = parts.getOrNull(0)?.let { Regex("\\d{44}").find(it)?.value }
                environment = parts.getOrNull(2)
            } else {
                // QR v1: ?chNFe=...&tpAmb=...
                key = query["chNFe"]?.let { Regex("\\d{44}").find(it)?.value }
                environment = query["tpAmb"]
            }
            if (key == null) key = Regex("\\d{44}").find(raw)?.value
            if (key == null) return QrCheck(raw, raw, null, null, QrProblem.NO_ACCESS_KEY)

            val state = UF[key.substring(0, 2)]
            val problem = when {
                !checkDigitOk(key) -> QrProblem.BAD_CHECK_DIGIT
                key.substring(20, 22) != "65" -> QrProblem.NOT_NFCE
                environment == "2" -> QrProblem.TEST_RECEIPT
                state !in SUPPORTED_STATES -> QrProblem.STATE_NOT_SUPPORTED
                else -> null
            }
            return QrCheck(raw, raw, key, state, problem)
        }

        /** Query parameters of a link. The NFC-e "p" value contains '|' and is kept whole. */
        private fun query(url: String): Map<String, String> {
            val q = url.substringAfter('?', "").substringBefore('#')
            if (q.isEmpty()) return emptyMap()
            return q.split('&').mapNotNull { pair ->
                val name = pair.substringBefore('=')
                if (name.isEmpty()) null
                else name to try {
                    URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
                } catch (_: Exception) {
                    pair.substringAfter('=', "")
                }
            }.toMap()
        }

        /** Modulo-11 check digit of the 44-digit key, weights 2..9 from the right. */
        fun checkDigitOk(key: String): Boolean {
            if (key.length != 44 || key.any { !it.isDigit() }) return false
            var weight = 2
            var sum = 0
            for (i in 42 downTo 0) {
                sum += (key[i] - '0') * weight
                weight = if (weight == 9) 2 else weight + 1
            }
            val r = sum % 11
            val dv = if (r < 2) 0 else 11 - r
            return dv == key[43] - '0'
        }
    }
}
