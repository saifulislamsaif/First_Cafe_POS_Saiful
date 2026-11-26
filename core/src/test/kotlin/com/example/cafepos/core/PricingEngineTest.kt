package com.example.cafepos.core

import com.example.cafepos.core.Fixtures.catalog
import com.example.cafepos.core.Fixtures.dhaka
import com.example.cafepos.core.Fixtures.tc06Lines
import com.example.cafepos.core.catalog.OrderDiscount
import com.example.cafepos.core.catalog.Selection
import com.example.cafepos.core.money.Money
import com.example.cafepos.core.pricing.CartLine
import com.example.cafepos.core.pricing.CouponStatus
import com.example.cafepos.core.pricing.InvalidOrderException
import com.example.cafepos.core.pricing.priceOrder
import com.example.cafepos.core.time.BusinessDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class PricingEngineTest {
    private fun bdt(v: Long) = v * 100
    private fun bdt(v: String) = Money.parse(v)!!

    @Test fun `TC-05 unit prices of X Y Z`() {
        val b = priceOrder(listOf(CartLine(Fixtures.X, 1), CartLine(Fixtures.Y, 1), CartLine(Fixtures.Z, 1)), catalog, null, dhaka("2026-11-20T10:00"))
        assertEquals(listOf(bdt(410), bdt(310), bdt(180)), b.lines.map { it.unitPrice })
    }

    @Test fun `TC-06 happy hour and coupon`() {
        val b = priceOrder(tc06Lines, catalog, "DEVS10", dhaka("2026-11-20T15:30"))
        assertEquals(bdt(1360), b.linesTotal)
        assertEquals(bdt(120), b.promotion("P1"))
        assertEquals(bdt(82), b.promotion("P2"))
        assertEquals(bdt(1158), b.subtotal)
        assertEquals("C1", b.discount!!.id)
        assertEquals(bdt("115.80"), b.discountAmount)
        assertEquals(bdt(80), b.eligibleDiscounts.first { it.id == "T1" }.amount)
        assertEquals(CouponStatus.APPLIED, b.couponStatus)
        assertEquals(bdt("52.11"), b.vat)
        assertEquals(bdt("1094.31"), b.totalExact)
        assertEquals(bdt(1094), b.payable)
    }

    @Test fun `TC-07 at 17_00_00 no happy hour and coupon capped`() {
        val b = priceOrder(tc06Lines, catalog, "DEVS10", dhaka("2026-11-20T17:00:00"))
        assertEquals(0L, b.promotion("P2"))
        assertEquals(bdt(120), b.promotion("P1"))
        assertEquals(bdt(1240), b.subtotal)
        assertEquals("C1", b.discount!!.id)
        assertEquals(bdt(120), b.discountAmount)
        assertEquals(bdt("56.00"), b.vat)
        assertEquals(bdt(1176), b.payable)
    }

    @Test fun `happy hour boundaries - 15_00_00 in, 16_59_59 in, 14_59_59 out`() {
        assertEquals(bdt(82), priceOrder(tc06Lines, catalog, null, dhaka("2026-11-20T15:00:00")).promotion("P2"))
        assertEquals(bdt(82), priceOrder(tc06Lines, catalog, null, dhaka("2026-11-20T16:59:59")).promotion("P2"))
        assertEquals(0L, priceOrder(tc06Lines, catalog, null, dhaka("2026-11-20T14:59:59")).promotion("P2"))
    }

    @Test fun `TC-08 coupon expired on 1 Dec, T1 applies`() {
        val b = priceOrder(tc06Lines, catalog, "DEVS10", dhaka("2026-12-01T15:30"))
        assertEquals(CouponStatus.EXPIRED, b.couponStatus)
        assertEquals("T1", b.discount!!.id)
        assertEquals(bdt(80), b.discountAmount)
        assertEquals(bdt("53.90"), b.vat)
        assertEquals(bdt(1132), b.payable)
    }

    @Test fun `coupon valid until 23_59_59 on 30 Nov and expired at exactly 1 Dec 00_00`() {
        assertEquals(CouponStatus.APPLIED, priceOrder(tc06Lines, catalog, "DEVS10", dhaka("2026-11-30T23:59:59")).couponStatus)
        assertEquals(CouponStatus.EXPIRED, priceOrder(tc06Lines, catalog, "DEVS10", dhaka("2026-12-01T00:00:00")).couponStatus)
    }

    @Test fun `TC-09 server time decides, the business day is 20 Nov`() {
        // The engine never sees the device clock: it only receives serverTime (see ServerTimeKeeperTest for the clock part).
        val serverTime = dhaka("2026-11-20T15:30")
        val b = priceOrder(tc06Lines, catalog, "DEVS10", serverTime)
        assertEquals(bdt(1094), b.payable)
        assertEquals(LocalDate.of(2026, 11, 20), BusinessDay.of(serverTime, catalog.timeZone))
    }

    @Test fun `Q6 one more brownie - P1 unchanged, payable 1216`() {
        val lines = listOf(CartLine(Fixtures.X, 2), CartLine(Fixtures.croissant, 2), CartLine(Fixtures.brownie, 3))
        val b = priceOrder(lines, catalog, "DEVS10", dhaka("2026-11-20T15:30"))
        assertEquals(bdt(120), b.promotion("P1"))
        assertEquals(bdt(1278), b.subtotal)
        assertEquals(bdt(120), b.discountAmount) // C1 capped
        assertEquals(bdt("57.90"), b.vat)
        assertEquals(bdt(1216), b.payable)
    }

    @Test fun `VAT 47_025 rounds half-up to 47_03 (O3)`() {
        val lines = listOf(CartLine(Selection("iced_tea", "large"), 3), CartLine(Selection("chicken_sandwich"), 2))
        val b = priceOrder(lines, catalog, "DEVS10", dhaka("2026-11-20T16:59"))
        assertEquals(bdt("940.50"), b.discountedSubtotal)
        assertEquals(bdt("47.03"), b.vat)
        assertEquals(bdt(988), b.payable)
    }

    @Test fun `tie between T1 and coupon picks T1`() {
        // Chicken Sandwich x2 = 640.00 subtotal; coupon 10% = 64.00; make T1 also 64.00 to force a tie.
        val tieCatalog = catalog.copy(orderDiscounts = listOf(
            OrderDiscount.Threshold("T1", "t", minSubtotal = bdt(100), amountOff = bdt(64)),
            OrderDiscount.Coupon("C1", "c", code = "DEVS10", percentBp = 1000, cap = bdt(120), validUntil = "2026-12-01T00:00"),
        ))
        val b = priceOrder(listOf(CartLine(Selection("chicken_sandwich"), 2)), tieCatalog, "DEVS10", dhaka("2026-11-20T10:00"))
        assertEquals(bdt(640), b.subtotal)
        assertEquals(listOf(bdt(64), bdt(64)), b.eligibleDiscounts.map { it.amount })
        assertEquals("T1", b.discount!!.id)
        assertEquals(CouponStatus.NOT_BEST, b.couponStatus)
    }

    @Test fun `invalid line is rejected with all violations`() {
        try {
            priceOrder(listOf(CartLine(Selection("latte"), 1)), catalog, null, dhaka("2026-11-20T10:00"))
            throw AssertionError("expected InvalidOrderException")
        } catch (e: InvalidOrderException) {
            assertEquals(listOf("size"), e.violations.map { it.ruleId })
        }
    }

    @Test fun `unknown coupon is reported invalid and ignored`() {
        val b = priceOrder(tc06Lines, catalog, "NOPE", dhaka("2026-11-20T15:30"))
        assertEquals(CouponStatus.INVALID, b.couponStatus)
        assertEquals("T1", b.discount!!.id)
    }

    @Test fun `no discount below threshold and without coupon`() {
        val b = priceOrder(listOf(CartLine(Selection("brownie"), 1)), catalog, null, dhaka("2026-11-20T10:00"))
        assertNull(b.discount)
        assertEquals(bdt(126), b.payable) // 120 + 6.00 VAT
    }

    @Test fun `catalog is data - swapping to version 2 changes Latte without code changes`() {
        val v2 = com.example.cafepos.core.api.FakeCatalogData.v2
        val b = priceOrder(listOf(CartLine(Fixtures.X, 1)), v2, null, dhaka("2026-11-20T10:00"))
        assertEquals(bdt(430), b.unitPriceOfFirst())
        assertEquals(2, b.catalogVersion)
    }

    private fun com.example.cafepos.core.pricing.PriceBreakdown.unitPriceOfFirst() = lines.first().unitPrice
}
