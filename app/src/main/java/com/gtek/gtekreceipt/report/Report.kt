package com.gtek.gtekreceipt.report

import com.gtek.gtekreceipt.data.Receipt
import com.gtek.gtekreceipt.data.ReceiptItem
import com.gtek.gtekreceipt.data.TrustStatus
import com.gtek.gtekreceipt.util.Br
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

enum class Granularity { DAY, MONTH }

/** One bar of the spending chart: a day or a month (first day of the month). */
data class Bucket(val start: LocalDate, val totalCents: Long, val count: Int)

/** [name] is null when the receipt has no store / payment name. */
data class GroupTotal(val name: String?, val detail: String?, val count: Int, val totalCents: Long)

data class ItemTotal(val name: String, val quantity: Double, val times: Int, val totalCents: Long)

data class Report(
    val count: Int,
    val totalCents: Long,
    val averageCents: Long,
    val itemsCount: Int,
    val taxesCents: Long,
    val discountCents: Long,
    val unverifiedCount: Int,
    val granularity: Granularity,
    val buckets: List<Bucket>,
    val stores: List<GroupTotal>,
    val payments: List<GroupTotal>,
    val topItems: List<ItemTotal>,
    /**
     * Spending by item category ([GroupTotal.count] = items, [GroupTotal.detail] = the category's group).
     * Name null = not categorised yet.
     */
    val categories: List<GroupTotal> = emptyList(),
    /** Spending by category group ([GroupTotal.count] = items). Name null = no category / no group yet. */
    val groups: List<GroupTotal> = emptyList(),
) {
    val isEmpty get() = count == 0
}

/** Builds the report from receipts and their items. Pure Kotlin, so it is unit-tested. */
object ReportBuilder {

    /**
     * [days] is the filter's first and last day (inclusive), or null for "all time".
     * Ranges up to 62 days get daily bars, longer ones monthly bars. Days after [today] are left out.
     */
    fun build(
        receipts: List<Receipt>,
        items: List<ReceiptItem>,
        days: Pair<LocalDate, LocalDate>?,
        today: LocalDate = LocalDate.now(Br.ZONE),
        topItemCount: Int = 10,
        categoryNames: Map<Long, String> = emptyMap(),
        /** Category id → its group's name. */
        groupOfCategory: Map<Long, String> = emptyMap(),
    ): Report {
        val total = receipts.sumOf { it.totalCents ?: 0L }
        val count = receipts.size

        // Chart range
        val dates = receipts.map { localDate(it.issuedAt) }
        val first = days?.first ?: dates.minOrNull()
        val rawLast = days?.second ?: dates.maxOrNull() ?: today
        // Don't draw empty future days, but keep any receipt dated after today visible.
        val last = if (rawLast.isAfter(today)) maxOf(today, dates.maxOrNull() ?: today) else rawLast
        val granularity = if (first != null && ChronoUnit.DAYS.between(first, last) <= 61) Granularity.DAY else Granularity.MONTH
        val buckets = if (first == null || last.isBefore(first)) emptyList() else {
            val byKey = receipts.groupBy { key(localDate(it.issuedAt), granularity) }
            generateSequence(key(first, granularity)) { if (granularity == Granularity.DAY) it.plusDays(1) else it.plusMonths(1) }
                .takeWhile { !it.isAfter(last) }
                .map { k -> byKey[k].orEmpty().let { Bucket(k, it.sumOf { r -> r.totalCents ?: 0L }, it.size) } }
                .toList()
        }

        val stores = receipts
            .groupBy { r -> r.cnpj?.filter { it.isDigit() }?.ifEmpty { null } ?: r.storeName?.trim()?.uppercase() }
            .map { (_, list) ->
                val named = list.firstOrNull { it.storeName != null }
                GroupTotal(named?.storeName, named?.cnpj, list.size, list.sumOf { it.totalCents ?: 0L })
            }
            .sortedByDescending { it.totalCents }

        val payments = receipts
            .groupBy { it.paymentMethod?.trim() }
            .map { (name, list) -> GroupTotal(name, null, list.size, list.sumOf { it.totalCents ?: 0L }) }
            .sortedByDescending { it.totalCents }

        val topItems = items
            .filter { !it.name.isNullOrBlank() }
            .groupBy { it.name!!.trim().replace(Regex("\\s+"), " ").uppercase() }
            .map { (_, list) ->
                ItemTotal(
                    name = list.first().name!!.trim(),
                    quantity = list.sumOf { it.quantity ?: 0.0 },
                    times = list.size,
                    totalCents = list.sumOf { it.totalCents ?: 0L },
                )
            }
            .sortedByDescending { it.totalCents }
            .take(topItemCount)

        return Report(
            count = count,
            totalCents = total,
            averageCents = if (count > 0) Math.round(total.toDouble() / count) else 0L,
            itemsCount = items.size,
            taxesCents = receipts.sumOf { it.taxesCents ?: 0L },
            discountCents = receipts.sumOf { it.discountCents ?: 0L },
            unverifiedCount = receipts.count { it.status == TrustStatus.UNVERIFIED },
            granularity = granularity,
            buckets = buckets,
            stores = stores,
            payments = payments,
            topItems = topItems,
            categories = items
                .groupBy { it.categoryId?.takeIf { id -> id in categoryNames } }
                .map { (id, list) ->
                    GroupTotal(id?.let { categoryNames[it] }, id?.let { groupOfCategory[it] }, list.size, list.sumOf { it.totalCents ?: 0L })
                }
                .sortedByDescending { it.totalCents },
            groups = items
                .groupBy { it.categoryId?.let { id -> groupOfCategory[id] } }
                .map { (name, list) -> GroupTotal(name, null, list.size, list.sumOf { it.totalCents ?: 0L }) }
                .sortedByDescending { it.totalCents },
        )
    }

    private fun localDate(epochMs: Long): LocalDate = Instant.ofEpochMilli(epochMs).atZone(Br.ZONE).toLocalDate()

    private fun key(d: LocalDate, g: Granularity): LocalDate = if (g == Granularity.DAY) d else d.withDayOfMonth(1)
}
