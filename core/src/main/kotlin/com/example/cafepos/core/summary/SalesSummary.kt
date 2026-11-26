package com.example.cafepos.core.summary

import com.example.cafepos.core.money.Money
import com.example.cafepos.core.pricing.PriceBreakdown
import com.example.cafepos.core.seed.SeedOrder
import com.example.cafepos.core.seed.SeedPayment
import com.example.cafepos.core.seed.SeedOrders
import com.example.cafepos.core.catalog.Catalog
import com.example.cafepos.core.pricing.priceOrder

data class UnitsSold(val productId: String, val productName: String, val units: Int)

data class SummaryOrder(
    val payable: Long,
    val items: List<UnitsSold>,
    val cashAmount: Long,
    val cardAmount: Long,
    val synced: Boolean,
)

data class TopItem(val productId: String, val productName: String, val units: Int)

data class SalesSummary(
    val totalPayable: Long,
    val orderCount: Int,
    val topItem: TopItem?,
    val cashTotal: Long,
    val cardTotal: Long,
    val unsyncedCount: Int,
)

/**
 * Pure aggregation. Units sold = line quantity, so free bakery units count as sold.
 * Split payments are counted by their parts. Top item ties break by name.
 */
fun summarize(orders: List<SummaryOrder>): SalesSummary {
    val units = orders.flatMap { it.items }
        .groupBy { it.productId }
        .map { (id, list) -> TopItem(id, list.first().productName, list.sumOf { it.units }) }
    val top = units.sortedWith(compareByDescending<TopItem> { it.units }.thenBy { it.productName }).firstOrNull()
    return SalesSummary(
        totalPayable = orders.sumOf { it.payable },
        orderCount = orders.size,
        topItem = top,
        cashTotal = orders.sumOf { it.cashAmount },
        cardTotal = orders.sumOf { it.cardAmount },
        unsyncedCount = orders.count { !it.synced },
    )
}

/** Card/cash split for a seed order, given its priced payable. */
fun SeedPayment.split(payable: Long): Pair<Long, Long> = when (this) {
    SeedPayment.Cash -> 0L to payable
    SeedPayment.Card -> payable to 0L
    is SeedPayment.Split -> cardAmount to (payable - cardAmount)
}

data class PricedSeed(val seed: SeedOrder, val serverTime: Long, val breakdown: PriceBreakdown, val cardAmount: Long, val cashAmount: Long)

/** Prices Appendix B with the given catalog (used by ANSWERS.md, the seeder and TC-18). */
fun priceSeeds(catalog: Catalog, seeds: List<SeedOrder> = SeedOrders.appendixB): List<PricedSeed> = seeds.map { seed ->
    val time = seed.serverTime(SeedOrders.DAY, catalog.timeZone)
    val breakdown = priceOrder(seed.lines, catalog, seed.coupon, time)
    val (card, cash) = seed.payment.split(breakdown.payable)
    PricedSeed(seed, time, breakdown, card, cash)
}

fun PricedSeed.toSummaryOrder(synced: Boolean = true) = SummaryOrder(
    payable = breakdown.payable,
    items = breakdown.lines.map { UnitsSold(it.productId, it.productName, it.quantity) },
    cashAmount = cashAmount,
    cardAmount = cardAmount,
    synced = synced,
)

fun SalesSummary.describe(): String = buildString {
    appendLine("Total payable: ${Money.formatBdt(totalPayable)}")
    appendLine("Orders: $orderCount")
    appendLine("Top item: ${topItem?.let { "${it.productName} (${it.units} units)" } ?: "-"}")
    appendLine("Cash total: ${Money.formatBdt(cashTotal)}")
    appendLine("Card total: ${Money.formatBdt(cardTotal)}")
    append("Not yet synced: $unsyncedCount")
}
