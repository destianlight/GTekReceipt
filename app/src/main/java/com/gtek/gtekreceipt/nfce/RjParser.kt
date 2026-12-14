package com.gtek.gtekreceipt.nfce

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

data class ParsedItem(
    val name: String,
    val code: String?,
    val quantity: Double?,
    val unit: String?,
    val unitPrice: Double?,
    val totalCents: Long?,
)

data class ParsedReceipt(
    val storeName: String?,
    val cnpj: String?,
    val address: String?,
    val accessKey: String?,
    val number: String?,
    val series: String?,
    /** Issue time as written on the receipt (with its UTC offset when the page gives one). */
    val issuedAt: OffsetDateTime?,
    val protocol: String?,
    val items: List<ParsedItem>,
    val itemsCountOnPage: Int?,
    /** "Valor total" when the page shows discounts; otherwise null. */
    val subtotalCents: Long?,
    val discountCents: Long?,
    /** "Valor a pagar". */
    val totalCents: Long?,
    val taxesCents: Long?,
    /** e.g. "Pagamento Instantâneo (PIX)". Several are joined with " + ". */
    val paymentMethod: String?,
    val paidCents: Long?,
) {
    val itemsSumCents: Long get() = items.sumOf { it.totalCents ?: 0L }

    /** True when the items add up to the receipt's total (before discounts, when there are any). */
    val sumMatches: Boolean
        get() {
            val target = subtotalCents ?: totalCents ?: return false
            if (items.isEmpty() || items.any { it.totalCents == null }) return false
            if (itemsSumCents != target) return false
            if (subtotalCents != null && totalCents != null) {
                return subtotalCents - (discountCents ?: 0L) == totalCents
            }
            return true
        }
}

class ReceiptParseException(message: String) : Exception(message)

/**
 * Reads the Rio de Janeiro NFC-e result page (resultadoQRCode2.faces), as captured by the WebView.
 * Selectors were checked against a real receipt on 2026-12-14 (see nfce-rj-findings.md).
 */
object RjParser {

    fun parse(html: String): ParsedReceipt {
        val doc = Jsoup.parse(html)

        val storeName = doc.selectFirst(".txtTopo")?.text()?.clean()
        val textDivs = doc.select("div.txtCenter div.text")
        val cnpj = textDivs.firstOrNull { it.text().contains("CNPJ", ignoreCase = true) }?.text()
            ?.let { Regex("\\d{2}\\.?\\d{3}\\.?\\d{3}/?\\d{4}-?\\d{2}").find(it)?.value }
        val address = textDivs.firstOrNull { !it.text().contains("CNPJ", ignoreCase = true) }?.text()
            ?.split(',')?.map { it.clean() }?.filter { it.isNotEmpty() }?.joinToString(", ")
            ?.ifEmpty { null }

        val items = doc.select("tr[id^=Item]").map { row -> item(row) }

        // Totals block: each line is a <label> followed by a .totalNumb value.
        var itemsCount: Int? = null
        var subtotal: Long? = null
        var discount: Long? = null
        var total: Long? = null
        var taxes: Long? = null
        val payments = mutableListOf<Pair<String, Long?>>()
        val totalsBlock = doc.getElementById("totalNota") ?: doc
        for (label in totalsBlock.select("label")) {
            val text = label.text().clean()
            val value = label.nextElementSibling()?.takeIf { it.hasClass("totalNumb") }?.text()?.clean()
            val lower = text.lowercase()
            when {
                lower.startsWith("qtd. total de itens") -> itemsCount = value?.filter { it.isDigit() }?.toIntOrNull()
                lower.startsWith("valor total") -> subtotal = cents(value)
                lower.startsWith("descontos") -> discount = cents(value)
                lower.startsWith("valor a pagar") -> total = cents(value)
                lower.startsWith("forma de pagamento") -> Unit
                lower.startsWith("troco") -> Unit
                lower.contains("tributos") -> taxes = cents(value)
                label.hasClass("tx") -> payments += paymentName(text) to cents(value)
            }
        }

        val info = doc.select("li").map { it.text().clean() }.firstOrNull { it.contains("Emissão:") }
        val numberMatch = info?.let { Regex("Número:\\s*(\\d+)").find(it) }
        val seriesMatch = info?.let { Regex("Série:\\s*(\\d+)").find(it) }
        val issued = info?.let {
            Regex("Emissão:\\s*(\\d{2}/\\d{2}/\\d{4})\\s+(\\d{2}:\\d{2}:\\d{2})\\s*([+-]\\d{2}:\\d{2})?").find(it)
        }?.let { m -> issuedAt(m.groupValues[1], m.groupValues[2], m.groupValues[3]) }
        val protocol = doc.select("li").map { it.text() }
            .firstNotNullOfOrNull { Regex("Protocolo de Autorização:\\s*(\\d+)").find(it)?.groupValues?.get(1) }

        val accessKey = doc.selectFirst("span.chave")?.text()?.filter { it.isDigit() }?.takeIf { it.length == 44 }

        if (items.isEmpty() && total == null) {
            throw ReceiptParseException("The page doesn't look like an RJ receipt: no items and no total were found.")
        }

        return ParsedReceipt(
            storeName = storeName?.ifEmpty { null },
            cnpj = cnpj,
            address = address,
            accessKey = accessKey,
            number = numberMatch?.groupValues?.get(1),
            series = seriesMatch?.groupValues?.get(1),
            issuedAt = issued,
            protocol = protocol,
            items = items,
            itemsCountOnPage = itemsCount,
            subtotalCents = subtotal,
            discountCents = discount,
            totalCents = total,
            taxesCents = taxes,
            paymentMethod = payments.joinToString(" + ") { it.first }.ifEmpty { null },
            paidCents = payments.mapNotNull { it.second }.takeIf { it.isNotEmpty() }?.sum(),
        )
    }

    private fun item(row: Element): ParsedItem {
        val name = row.selectFirst("span.txtTit")?.text()?.clean().orEmpty()
        val code = row.selectFirst(".RCod")?.text()
            ?.let { Regex("Código:\\s*([^)]+)").find(it)?.groupValues?.get(1)?.clean() }
            ?.ifEmpty { null }
        val qty = row.selectFirst(".Rqtd")?.text()?.substringAfter(':')?.let { decimal(it) }?.toDouble()
        val unit = row.selectFirst(".RUN")?.text()?.substringAfter(':')?.clean()?.ifEmpty { null }
        val unitPrice = row.selectFirst(".RvlUnit")?.text()?.substringAfter(':')?.let { decimal(it) }?.toDouble()
        val total = cents(row.selectFirst("span.valor")?.text())
        return ParsedItem(name, code, qty, unit, unitPrice, total)
    }

    /** "17 - Pagamento Instantâneo (PIX)" → "Pagamento Instantâneo (PIX)". */
    private fun paymentName(label: String) = label.replace(Regex("^\\d+\\s*-\\s*"), "").clean()

    private fun issuedAt(date: String, time: String, offset: String): OffsetDateTime? = try {
        val local = LocalDateTime.parse("$date $time", DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"))
        // Receipts without an offset are Brasília time.
        local.atOffset(if (offset.isNotEmpty()) ZoneOffset.of(offset) else ZoneOffset.ofHours(-3))
    } catch (_: Exception) {
        null
    }

    /** Brazilian number ("1.234,56", "39,9", "0,325") → BigDecimal, or null. */
    fun decimal(text: String?): BigDecimal? {
        val t = text?.clean()?.replace("R$", "")?.trim() ?: return null
        val m = Regex("-?[\\d.]*\\d(,\\d+)?").find(t) ?: return null
        return try {
            BigDecimal(m.value.replace(".", "").replace(',', '.'))
        } catch (_: NumberFormatException) {
            null
        }
    }

    fun cents(text: String?): Long? =
        decimal(text)?.setScale(2, RoundingMode.HALF_UP)?.movePointRight(2)?.longValueExact()

    /** Collapses whitespace, including non-breaking spaces. */
    private fun String.clean() = replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()
}
