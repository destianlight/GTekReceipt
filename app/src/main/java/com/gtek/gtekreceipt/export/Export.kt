package com.gtek.gtekreceipt.export

import com.gtek.gtekreceipt.data.Receipt
import com.gtek.gtekreceipt.data.ReceiptItem
import com.gtek.gtekreceipt.util.Br
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Words used in the exported file, in the app's language (filled from string resources). */
data class ExportLabels(
    val sheetReceipts: String,
    val sheetItems: String,
    val sheetSummary: String,
    /** 17 headers, in the order of [Export.receiptColumns]. */
    val receiptCols: List<String>,
    /** 12 headers, in the order of [Export.itemColumns]. */
    val itemCols: List<String>,
    /** 17 headers, in the order of [Export.csvColumns]. */
    val csvCols: List<String>,
    /** Summary sheet row labels: ledger, period, receipts, total, exported at. */
    val summaryRows: List<String>,
    val yes: String,
    val no: String,
    val unknownStore: String,
    /** Display names for TrustStatus and ReceiptSource values, by enum name. */
    val statusNames: Map<String, String>,
    val sourceNames: Map<String, String>,
)

data class ExportData(
    val ledgerName: String,
    val periodLabel: String,
    val receipts: List<Receipt>,
    /** Items by receipt id. */
    val items: Map<Long, List<ReceiptItem>>,
    val exportedAt: Long = System.currentTimeMillis(),
    /** Category names by id. */
    val categoryNames: Map<Long, String> = emptyMap(),
    /** Category id → its group's name. */
    val groupOfCategory: Map<Long, String> = emptyMap(),
)

/**
 * Writes receipts to a real Excel file (.xlsx: Receipts, Items and Summary sheets, real dates and numbers)
 * or to a CSV that Brazilian Excel opens directly (";" separator, "," decimals, UTF-8 BOM).
 * Pure Kotlin (java.util.zip), so it is unit-tested.
 */
object Export {
    const val receiptColumns = 17
    const val itemColumns = 12
    const val csvColumns = 17

    // ---------------- CSV ----------------

    fun csv(out: OutputStream, d: ExportData, l: ExportLabels) {
        require(l.csvCols.size == csvColumns)
        val w = OutputStreamWriter(out, Charsets.UTF_8)
        w.write("﻿")
        fun row(cells: List<String?>) {
            w.write(cells.joinToString(";") { csvCell(it) })
            w.write("\r\n")
        }
        row(l.csvCols)
        val dt = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
        for (r in d.receipts) {
            val date = dt.format(Instant.ofEpochMilli(r.issuedAt).atZone(Br.ZONE))
            val common = listOf(r.displayId, date, r.storeName ?: l.unknownStore, Br.cnpj(r.cnpj))
            val tail = listOf(
                brMoney(r.totalCents), r.paymentMethod, l.statusNames[r.status.name] ?: r.status.name, r.accessKey,
            )
            val items = d.items[r.id].orEmpty()
            if (items.isEmpty()) {
                row(common + listOf(null, null, null, null, null, null, null, null, null) + tail)
            } else for (it in items) {
                row(
                    common + listOf(
                        it.position.toString(), it.code, it.name, it.categoryId?.let { c -> d.categoryNames[c] },
                        it.categoryId?.let { c -> d.groupOfCategory[c] },
                        brNumber(it.quantity), it.unit,
                        brNumber(it.unitPrice), brMoney(it.totalCents),
                    ) + tail
                )
            }
        }
        w.flush()
    }

    private fun csvCell(v: String?): String {
        if (v == null) return ""
        // Access keys and other long digit strings: keep them as text in Excel ("=""..."""), not 3.3E+43.
        val s = if (v.length >= 12 && v.all { it.isDigit() }) "=\"$v\"" else v
        return if (s.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
    }

    private fun brMoney(cents: Long?): String? = cents?.let { BigDecimal.valueOf(it, 2).toPlainString().replace('.', ',') }

    private fun brNumber(v: Double?): String? = v?.let { BigDecimal.valueOf(it).stripTrailingZeros().toPlainString().replace('.', ',') }

    // ---------------- XLSX ----------------

    private sealed interface Cell
    private data class Txt(val v: String) : Cell
    private data class Num(val v: Double, val style: Int) : Cell
    private data object Empty : Cell

    // Style ids (see STYLES)
    private const val S_HEADER = 1
    private const val S_DATE = 2
    private const val S_MONEY = 3
    private const val S_QTY = 4
    private const val S_PRICE = 5
    private const val S_INT = 6
    private const val S_TITLE = 7

    private fun t(v: String?): Cell = if (v.isNullOrEmpty()) Empty else Txt(v)
    private fun money(c: Long?): Cell = if (c == null) Empty else Num(c / 100.0, S_MONEY)
    private fun date(ms: Long): Cell = Num(excelDate(ms), S_DATE)
    private fun int(v: Number?): Cell = if (v == null) Empty else Num(v.toDouble(), S_INT)

    /** Excel serial date (days since 1899-12-30) in Brasília local time. */
    fun excelDate(epochMs: Long): Double {
        val local = LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), Br.ZONE)
        val base = LocalDateTime.of(1899, 12, 30, 0, 0)
        return ChronoUnit.SECONDS.between(base, local) / 86400.0
    }

    fun xlsx(out: OutputStream, d: ExportData, l: ExportLabels) {
        require(l.receiptCols.size == receiptColumns && l.itemCols.size == itemColumns && l.summaryRows.size == 5)

        val receiptRows = d.receipts.map { r ->
            listOf(
                t(r.displayId), date(r.issuedAt), t(r.storeName ?: l.unknownStore), t(Br.cnpj(r.cnpj)), t(r.address),
                int(r.itemsCount), money(r.subtotalCents), money(r.discountCents), money(r.totalCents), t(r.paymentMethod),
                money(r.taxesCents), t(l.statusNames[r.status.name] ?: r.status.name),
                t(l.sourceNames[r.source.name] ?: r.source.name), t(r.accessKey), t(r.noteNumber), t(r.series),
                t(if (r.dateEstimated) l.yes else l.no),
            )
        }
        val itemRows = d.receipts.flatMap { r ->
            d.items[r.id].orEmpty().map { it ->
                listOf(
                    t(r.displayId), date(r.issuedAt), t(r.storeName ?: l.unknownStore), int(it.position), t(it.code),
                    t(it.name), t(it.categoryId?.let { c -> d.categoryNames[c] }), t(it.categoryId?.let { c -> d.groupOfCategory[c] }),
                    it.quantity?.let { q -> Num(q, S_QTY) } ?: Empty, t(it.unit),
                    it.unitPrice?.let { p -> Num(p, S_PRICE) } ?: Empty, money(it.totalCents),
                )
            }
        }
        val summary = listOf(
            listOf(t(l.summaryRows[0]), t(d.ledgerName)),
            listOf(t(l.summaryRows[1]), t(d.periodLabel)),
            listOf(t(l.summaryRows[2]), int(d.receipts.size)),
            listOf(t(l.summaryRows[3]), money(d.receipts.sumOf { it.totalCents ?: 0L })),
            listOf(t(l.summaryRows[4]), date(d.exportedAt)),
        )

        val sheets = listOf(
            sheetName(l.sheetReceipts) to sheetXml(
                l.receiptCols, receiptRows,
                widths = listOf(11, 17, 34, 20, 40, 7, 12, 11, 12, 28, 12, 14, 16, 48, 10, 7, 10),
            ),
            sheetName(l.sheetItems) to sheetXml(
                l.itemCols, itemRows, widths = listOf(11, 17, 30, 5, 10, 44, 16, 18, 9, 6, 12, 12),
            ),
            sheetName(l.sheetSummary) to sheetXml(null, summary, widths = listOf(22, 40), firstBold = true),
        )

        val zip = ZipOutputStream(out)
        fun put(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        put("[Content_Types].xml", buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
            append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
            append("""<Default Extension="xml" ContentType="application/xml"/>""")
            append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
            append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
            sheets.indices.forEach {
                append("""<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
            }
            append("</Types>")
        })
        put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
        put("xl/workbook.xml", buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
            append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
            sheets.forEachIndexed { i, (name, _) -> append("""<sheet name="${esc(name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""") }
            append("</sheets></workbook>")
        })
        put("xl/_rels/workbook.xml.rels", buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
            sheets.indices.forEach {
                append("""<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""")
            }
            append("""<Relationship Id="rId${sheets.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
            append("</Relationships>")
        })
        put("xl/styles.xml", STYLES)
        sheets.forEachIndexed { i, (_, xml) -> put("xl/worksheets/sheet${i + 1}.xml", xml) }
        zip.finish()
    }

    private fun sheetXml(header: List<String>?, rows: List<List<Cell>>, widths: List<Int>, firstBold: Boolean = false): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        if (header != null) {
            sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        }
        sb.append("<cols>")
        widths.forEachIndexed { i, w -> sb.append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
        sb.append("</cols><sheetData>")
        var rowNo = 0
        fun writeRow(cells: List<Cell>, headerRow: Boolean) {
            rowNo++
            sb.append("""<row r="$rowNo">""")
            cells.forEachIndexed { c, cell ->
                val ref = col(c) + rowNo
                when (cell) {
                    is Txt -> {
                        val s = if (headerRow || (firstBold && c == 0)) """ s="${if (headerRow) S_HEADER else S_TITLE}"""" else ""
                        sb.append("""<c r="$ref" t="inlineStr"$s><is><t xml:space="preserve">${esc(cell.v)}</t></is></c>""")
                    }
                    is Num -> sb.append("""<c r="$ref" s="${cell.style}"><v>${num(cell.v)}</v></c>""")
                    Empty -> Unit
                }
            }
            sb.append("</row>")
        }
        if (header != null) writeRow(header.map { Txt(it) }, true)
        rows.forEach { writeRow(it, false) }
        sb.append("</sheetData>")
        if (header != null) sb.append("""<autoFilter ref="A1:${col(header.size - 1)}${maxOf(1, rowNo)}"/>""")
        sb.append("</worksheet>")
        return sb.toString()
    }

    private fun num(v: Double): String = BigDecimal.valueOf(v).stripTrailingZeros().toPlainString()

    /** 0 → A, 25 → Z, 26 → AA */
    private fun col(i: Int): String {
        var n = i + 1
        val sb = StringBuilder()
        while (n > 0) {
            val r = (n - 1) % 26
            sb.insert(0, ('A' + r))
            n = (n - 1) / 26
        }
        return sb.toString()
    }

    /** Excel sheet names: max 31 chars, none of []:*?/\ */
    private fun sheetName(s: String) = s.replace(Regex("[\\[\\]:*?/\\\\]"), " ").take(31).ifBlank { "Sheet" }

    private fun esc(s: String) = buildString {
        for (ch in s) when {
            ch == '&' -> append("&amp;")
            ch == '<' -> append("&lt;")
            ch == '>' -> append("&gt;")
            ch == '"' -> append("&quot;")
            // XML 1.0 can't hold most control characters
            ch < ' ' && ch != '\t' && ch != '\n' && ch != '\r' -> append(' ')
            else -> append(ch)
        }
    }

    private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="4"><numFmt numFmtId="164" formatCode="dd/mm/yyyy hh:mm"/><numFmt numFmtId="165" formatCode="&quot;R$&quot; #,##0.00"/><numFmt numFmtId="166" formatCode="#,##0.###"/><numFmt numFmtId="167" formatCode="&quot;R$&quot; #,##0.00##"/></numFmts><fonts count="3"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF12A16B"/><bgColor indexed="64"/></patternFill></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="8"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/><xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="165" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="166" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="167" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="1" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/><xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs><cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles></styleSheet>"""
}
