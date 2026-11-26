package com.example.cafepos.core

import com.example.cafepos.core.api.FakeCatalogData
import com.example.cafepos.core.money.Money.format
import com.example.cafepos.core.pricing.CartLine
import com.example.cafepos.core.pricing.PriceBreakdown
import com.example.cafepos.core.pricing.priceOrder
import com.example.cafepos.core.summary.describe
import com.example.cafepos.core.summary.priceSeeds
import com.example.cafepos.core.summary.summarize
import com.example.cafepos.core.summary.toSummaryOrder
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Prints the numbers used in ANSWERS.md, computed by the real engine, and asserts them.
 * Run: ./gradlew :core:test --tests "*AnswersReport*" -i   (output is printed to the console)
 */
class AnswersReport {
    private val catalog = FakeCatalogData.v1

    @Test fun `Q1 to Q3 Appendix B`() {
        val priced = priceSeeds(catalog)
        println("=== Q1: payable per Appendix B order ===")
        priced.forEach { println("${it.seed.label}  ${it.seed.localTime}  payable ${format(it.breakdown.payable)}  (exact ${format(it.breakdown.totalExact)})") }
        val summary = summarize(priced.map { it.toSummaryOrder() })
        println("Day total: ${format(summary.totalPayable)}")
        println("=== Q2/Q3: summary for 2026-11-20 ===")
        println(summary.describe())

        assertEquals(listOf(347L, 876L, 988L, 1213L, 520L, 970L).map { it * 100 }, priced.map { it.breakdown.payable })
        assertEquals(491_400L, summary.totalPayable)
        assertEquals(232_500L, summary.cashTotal)
        assertEquals(258_900L, summary.cardTotal)
        assertEquals("croissant", summary.topItem!!.productId)
        assertEquals(9, summary.topItem!!.units)
    }

    @Test fun `Q4 O3 step by step`() {
        val o3 = priceSeeds(catalog).first { it.seed.label == "O3" }
        println("=== Q4: O3 working ===")
        println(explain(o3.breakdown))
        assertEquals(98_800L, o3.breakdown.payable)
    }

    @Test fun `Q6 TC-06 plus one brownie`() {
        val lines = listOf(CartLine(Fixtures.X, 2), CartLine(Fixtures.croissant, 2), CartLine(Fixtures.brownie, 3))
        val b = priceOrder(lines, catalog, "DEVS10", Fixtures.dhaka("2026-11-20T15:30"))
        println("=== Q6 ===")
        println(explain(b))
        assertEquals(121_600L, b.payable)
    }

    @Test fun `TC-06 breakdown`() {
        val b = priceOrder(Fixtures.tc06Lines, catalog, "DEVS10", Fixtures.dhaka("2026-11-20T15:30"))
        println("=== TC-06 ===")
        println(explain(b))
    }

    private fun explain(b: PriceBreakdown) = buildString {
        b.lines.forEach { l ->
            appendLine("  ${l.description}: unit ${format(l.unitPrice)} x ${l.quantity} = ${format(l.lineTotal)}" + if (l.freeUnits > 0) " (free units: ${l.freeUnits})" else "")
        }
        appendLine("  Lines total: ${format(b.linesTotal)}")
        b.promotions.forEach { appendLine("  ${it.id} ${it.name}: -${format(it.amount)}") }
        appendLine("  Subtotal: ${format(b.subtotal)}")
        b.eligibleDiscounts.forEach { appendLine("  eligible ${it.id}: ${format(it.amount)}") }
        appendLine("  Discount applied: ${b.discount?.let { "${it.id} -${format(it.amount)}" } ?: "none"} (coupon ${b.couponStatus})")
        appendLine("  Discounted subtotal: ${format(b.discountedSubtotal)}")
        appendLine("  VAT ${b.vatBasisPoints / 100}%: ${format(b.vat)}")
        appendLine("  Total exact: ${format(b.totalExact)}")
        append("  Payable: ${format(b.payable)}")
    }
}
