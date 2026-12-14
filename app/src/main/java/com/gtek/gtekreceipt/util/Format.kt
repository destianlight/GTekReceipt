package com.gtek.gtekreceipt.util

import java.math.BigDecimal
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/** The app is set up for Brazil: money is always R$, dates are grouped by Brasília time. */
object Br {
    val ZONE: ZoneId = ZoneId.of("America/Sao_Paulo")
    val LOCALE: Locale = Locale.forLanguageTag("pt-BR")

    /** 12179 → "R$ 121,79" (Brazilian style in both languages). */
    fun money(cents: Long?): String =
        if (cents == null) "—" else NumberFormat.getCurrencyInstance(LOCALE).format(BigDecimal.valueOf(cents, 2)).replace(' ', ' ')

    /** 2.0 → "2", 0.325 → "0,325" */
    fun qty(q: Double?): String {
        if (q == null) return "—"
        val nf = NumberFormat.getNumberInstance(LOCALE).apply { maximumFractionDigits = 4 }
        return nf.format(q)
    }

    fun unitPrice(p: Double?): String {
        if (p == null) return "—"
        val nf = NumberFormat.getCurrencyInstance(LOCALE).apply { maximumFractionDigits = 4 }
        return nf.format(p).replace(' ', ' ')
    }

    fun date(epochMs: Long, locale: Locale): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            .format(Instant.ofEpochMilli(epochMs).atZone(ZONE))

    fun dateTime(epochMs: Long, locale: Locale): String =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale)
            .format(Instant.ofEpochMilli(epochMs).atZone(ZONE))

    fun time(epochMs: Long, locale: Locale): String =
        DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale)
            .format(Instant.ofEpochMilli(epochMs).atZone(ZONE))

    fun shortDate(d: LocalDate, locale: Locale): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(d)

    /** "08628825002615" style CNPJ → "08.628.825/0026-15". Leaves anything else alone. */
    fun cnpj(raw: String?): String? {
        val d = raw?.filter { it.isDigit() } ?: return raw
        if (d.length != 14) return raw
        return "${d.substring(0, 2)}.${d.substring(2, 5)}.${d.substring(5, 8)}/${d.substring(8, 12)}-${d.substring(12)}"
    }

    fun accessKey(key: String?) = key?.chunked(4)?.joinToString(" ")
}

/** Date filter presets for the receipts list (and the reports in build 2). */
enum class DatePreset { TODAY, WEEK, MONTH, LAST_MONTH, YEAR, ALL, CUSTOM }

/** A date filter: preset plus, for CUSTOM, the chosen days (both inclusive). */
data class DateFilter(
    val preset: DatePreset = DatePreset.MONTH,
    val customStart: LocalDate? = null,
    val customEnd: LocalDate? = null,
) {
    /** First and last day (inclusive), or null for "all time". */
    fun days(today: LocalDate = LocalDate.now(Br.ZONE)): Pair<LocalDate, LocalDate>? = when (preset) {
        DatePreset.TODAY -> today to today
        // Weeks start on Sunday, as on Brazilian calendars.
        DatePreset.WEEK -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)).let { it to it.plusDays(6) }
        DatePreset.MONTH -> today.withDayOfMonth(1).let { it to it.with(TemporalAdjusters.lastDayOfMonth()) }
        DatePreset.LAST_MONTH -> today.minusMonths(1).withDayOfMonth(1).let { it to it.with(TemporalAdjusters.lastDayOfMonth()) }
        DatePreset.YEAR -> today.withDayOfYear(1).let { it to it.with(TemporalAdjusters.lastDayOfYear()) }
        DatePreset.ALL -> null
        DatePreset.CUSTOM -> if (customStart != null && customEnd != null) customStart to customEnd else null
    }

    /** Epoch-ms range: from inclusive, to exclusive. Nulls mean open-ended. */
    fun epochRange(): Pair<Long?, Long?> {
        val d = days() ?: return null to null
        val from = d.first.atStartOfDay(Br.ZONE).toInstant().toEpochMilli()
        val to = d.second.plusDays(1).atStartOfDay(Br.ZONE).toInstant().toEpochMilli()
        return from to to
    }
}
