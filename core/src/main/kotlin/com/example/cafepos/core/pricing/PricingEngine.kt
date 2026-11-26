package com.example.cafepos.core.pricing

import com.example.cafepos.core.catalog.Catalog
import com.example.cafepos.core.catalog.OrderDiscount
import com.example.cafepos.core.catalog.Promotion
import com.example.cafepos.core.catalog.Selection
import com.example.cafepos.core.catalog.Violation
import com.example.cafepos.core.catalog.validate
import com.example.cafepos.core.money.Money
import kotlinx.serialization.Serializable
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/** One cart line: a validated selection and how many of it. */
@Serializable
data class CartLine(val selection: Selection, val quantity: Int)

class InvalidOrderException(val violations: List<Violation>) :
    IllegalArgumentException("Order has violations: " + violations.joinToString { "${it.ruleId}: ${it.message}" })

@Serializable
data class PricedModifier(val optionId: String, val groupId: String, val name: String, val unitPrice: Long, val quantity: Int)

@Serializable
data class PricedLine(
    val lineNo: Int,
    val productId: String,
    val productName: String,
    val category: String,
    val basePrice: Long,
    val sizeId: String?,
    val sizeName: String?,
    val sizePrice: Long,
    val modifiers: List<PricedModifier>,
    val unitPrice: Long,
    val quantity: Int,
    val lineTotal: Long,
    /** Units of this line given free by a cheapest-free promotion. */
    val freeUnits: Int = 0,
    /** Sum of all line-level promotion amounts that landed on this line. */
    val promotionDiscount: Long = 0,
) {
    val description: String
        get() = buildString {
            append(productName)
            sizeName?.let { append(" ").append(it) }
            modifiers.forEach { m -> append(", ").append(m.name); if (m.quantity > 1) append(" x").append(m.quantity) }
        }
}

@Serializable
data class AppliedPromotion(val id: String, val name: String, val amount: Long)

@Serializable
data class AppliedDiscount(val id: String, val name: String, val amount: Long)

@Serializable
enum class CouponStatus { NONE, APPLIED, NOT_BEST, EXPIRED, INVALID }

@Serializable
data class PriceBreakdown(
    val catalogVersion: Int,
    val pricedAtServer: Long,
    val lines: List<PricedLine>,
    /** Sum of line totals (step 1). */
    val linesTotal: Long,
    /** Every promotion in the catalog with what it gave (0 if nothing). */
    val promotions: List<AppliedPromotion>,
    /** Step 4. */
    val subtotal: Long,
    /** Every order discount that was eligible, with its amount. */
    val eligibleDiscounts: List<AppliedDiscount>,
    /** Step 5: the one that won, or null. */
    val discount: AppliedDiscount?,
    val couponCode: String?,
    val couponStatus: CouponStatus,
    val discountedSubtotal: Long,
    val vatBasisPoints: Int,
    /** Step 6. */
    val vat: Long,
    /** Discounted subtotal + VAT, exact to the poisha. */
    val totalExact: Long,
    /** [totalExact] rounded half-up to whole BDT, in poisha. */
    val payable: Long,
) {
    val roundingAdjustment: Long get() = payable - totalExact
    val promotionTotal: Long get() = promotions.sumOf { it.amount }
    fun promotion(id: String): Long = promotions.firstOrNull { it.id == id }?.amount ?: 0L
    val discountAmount: Long get() = discount?.amount ?: 0L
}

/**
 * Prices an order. Pure: depends only on its arguments, so it runs in plain JVM tests.
 *
 * Order of application (Section 3):
 * 1. unit = base + size + sum(option x qty); line = unit x qty
 * 2-3. line promotions (cheapest-free, happy hour), each percentage rounded half-up per line
 * 4. subtotal = lines - promotions
 * 5. one order discount: the largest, ties go to the earliest in the catalog list
 * 6. VAT on the discounted subtotal (half-up to poisha), payable = (discounted + VAT) half-up to whole BDT
 */
fun priceOrder(lines: List<CartLine>, catalog: Catalog, coupon: String?, serverTime: Long): PriceBreakdown {
    val zone = ZoneId.of(catalog.timeZone)
    val localNow = LocalDateTime.ofInstant(Instant.ofEpochMilli(serverTime), zone)

    // Validate everything first; collect all violations of all lines.
    val violations = lines.flatMapIndexed { index, line ->
        val v = validate(line.selection, catalog).map { it.copy(message = "Line ${index + 1}: ${it.message}") }
        if (line.quantity < 1) v + Violation("quantity", "Line ${index + 1}: quantity must be at least 1") else v
    }
    if (violations.isNotEmpty()) throw InvalidOrderException(violations)

    // Step 1: unit price and line total.
    var priced = lines.mapIndexed { index, line ->
        val product = catalog.product(line.selection.productId)!!
        val size = line.selection.sizeId?.let { product.size(it) }
        val modifiers = line.selection.chosen.map { (optionId, qty) ->
            val group = catalog.groupOfOption(optionId)!!
            val option = group.options.first { it.id == optionId }
            PricedModifier(optionId, group.id, option.name, option.price, qty)
        }.sortedWith(compareBy({ product.groupIds.indexOf(it.groupId) }, { catalog.group(it.groupId)!!.options.indexOfFirst { o -> o.id == it.optionId } }))
        val unitPrice = product.basePrice + (size?.price ?: 0L) + modifiers.sumOf { Math.multiplyExact(it.unitPrice, it.quantity.toLong()) }
        PricedLine(
            lineNo = index + 1,
            productId = product.id,
            productName = product.name,
            category = product.category,
            basePrice = product.basePrice,
            sizeId = size?.id,
            sizeName = size?.name,
            sizePrice = size?.price ?: 0L,
            modifiers = modifiers,
            unitPrice = unitPrice,
            quantity = line.quantity,
            lineTotal = Math.multiplyExact(unitPrice, line.quantity.toLong()),
        )
    }
    val linesTotal = priced.sumOf { it.lineTotal }

    // Steps 2-3: line-level promotions in catalog order.
    val appliedPromotions = catalog.promotions.map { promo ->
        when (promo) {
            is Promotion.CheapestFree -> {
                val (amount, updated) = applyCheapestFree(priced, promo)
                priced = updated
                AppliedPromotion(promo.id, promo.name, amount)
            }
            is Promotion.HappyHour -> {
                val active = isWithin(localNow.toLocalTime(), parseTime(promo.start), parseTime(promo.end))
                var total = 0L
                if (active) {
                    priced = priced.map { line ->
                        if (line.category != promo.category) line else {
                            val off = Money.percentOf(line.lineTotal, promo.percentBp) // rounded per line
                            total += off
                            line.copy(promotionDiscount = line.promotionDiscount + off)
                        }
                    }
                }
                AppliedPromotion(promo.id, promo.name, total)
            }
        }
    }

    // Step 4.
    val subtotal = linesTotal - appliedPromotions.sumOf { it.amount }

    // Step 5: one order discount.
    val normalizedCoupon = coupon?.trim()?.takeIf { it.isNotEmpty() }
    var couponStatus = if (normalizedCoupon == null) CouponStatus.NONE else CouponStatus.INVALID
    var couponDiscountId: String? = null
    val eligible = catalog.orderDiscounts.mapNotNull { d ->
        when (d) {
            is OrderDiscount.Threshold ->
                if (subtotal >= d.minSubtotal) AppliedDiscount(d.id, d.name, minOf(d.amountOff, subtotal)) else null
            is OrderDiscount.Coupon -> {
                if (normalizedCoupon == null || !d.code.equals(normalizedCoupon, ignoreCase = true)) return@mapNotNull null
                val expired = d.validUntil != null && !localNow.isBefore(LocalDateTime.parse(d.validUntil))
                if (expired) {
                    couponStatus = CouponStatus.EXPIRED
                    null
                } else {
                    couponDiscountId = d.id
                    val raw = Money.percentOf(subtotal, d.percentBp)
                    AppliedDiscount(d.id, d.name, minOf(d.cap ?: Long.MAX_VALUE, raw))
                }
            }
        }
    }
    // maxBy-style with stable tie-break: first in catalog order wins a tie.
    val winner = eligible.fold(null as AppliedDiscount?) { best, d -> if (best == null || d.amount > best.amount) d else best }
        ?.takeIf { it.amount > 0 }
    if (couponDiscountId != null) {
        couponStatus = if (winner?.id == couponDiscountId) CouponStatus.APPLIED else CouponStatus.NOT_BEST
    }

    // Step 6.
    val discounted = subtotal - (winner?.amount ?: 0L)
    val vat = Money.percentOf(discounted, catalog.vatBasisPoints)
    val totalExact = discounted + vat
    val payable = Money.roundToWholeTaka(totalExact)

    return PriceBreakdown(
        catalogVersion = catalog.version,
        pricedAtServer = serverTime,
        lines = priced,
        linesTotal = linesTotal,
        promotions = appliedPromotions,
        subtotal = subtotal,
        eligibleDiscounts = eligible,
        discount = winner,
        couponCode = normalizedCoupon,
        couponStatus = couponStatus,
        discountedSubtotal = discounted,
        vatBasisPoints = catalog.vatBasisPoints,
        vat = vat,
        totalExact = totalExact,
        payable = payable,
    )
}

/** floor(units / groupSize) cheapest units of the category are free; returns the amount and lines with freeUnits set. */
private fun applyCheapestFree(lines: List<PricedLine>, promo: Promotion.CheapestFree): Pair<Long, List<PricedLine>> {
    require(promo.groupSize > 0) { "groupSize must be positive" }
    val units = lines.filter { it.category == promo.category }
        .flatMap { line -> List(line.quantity) { line } }
        .sortedWith(compareBy({ it.unitPrice }, { it.lineNo }))
    val freeCount = units.size / promo.groupSize
    val free = units.take(freeCount)
    val freeByLine = free.groupingBy { it.lineNo }.eachCount()
    val updated = lines.map { line ->
        val n = freeByLine[line.lineNo] ?: 0
        if (n == 0) line else line.copy(freeUnits = line.freeUnits + n, promotionDiscount = line.promotionDiscount + n * line.unitPrice)
    }
    return free.sumOf { it.unitPrice } to updated
}

private fun parseTime(text: String): LocalTime = LocalTime.parse(text)

/** start inclusive, end exclusive; supports windows crossing midnight. */
private fun isWithin(t: LocalTime, start: LocalTime, end: LocalTime): Boolean =
    if (start <= end) !t.isBefore(start) && t.isBefore(end) else !t.isBefore(start) || t.isBefore(end)
