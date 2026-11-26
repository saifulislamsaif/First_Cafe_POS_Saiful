package com.example.cafepos.core.seed

import com.example.cafepos.core.catalog.Selection
import com.example.cafepos.core.money.Money
import com.example.cafepos.core.pricing.CartLine
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

sealed interface SeedPayment {
    data object Cash : SeedPayment
    data object Card : SeedPayment
    /** Card for [cardAmount], the rest in cash. */
    data class Split(val cardAmount: Long) : SeedPayment
}

data class SeedOrder(
    val label: String,
    val localTime: LocalTime,
    val lines: List<CartLine>,
    val coupon: String?,
    val payment: SeedPayment,
) {
    fun serverTime(day: LocalDate, zoneId: String): Long = day.atTime(localTime).atZone(ZoneId.of(zoneId)).toInstant().toEpochMilli()
}

/** Appendix B, 20 November 2026. No prices here: the engine computes them. */
object SeedOrders {
    val DAY: LocalDate = LocalDate.of(2026, 11, 20)

    private fun line(productId: String, qty: Int, size: String? = null, vararg options: Pair<String, Int>) =
        CartLine(Selection(productId, size, options.toMap()), qty)

    val appendixB: List<SeedOrder> = listOf(
        SeedOrder(
            "O1", LocalTime.of(8, 40),
            listOf(line("americano", 1, "regular"), line("croissant", 1)),
            null, SeedPayment.Cash,
        ),
        SeedOrder(
            "O2", LocalTime.of(15, 10),
            listOf(line("latte", 2, "large", "oat" to 1), line("brownie", 3)),
            null, SeedPayment.Card,
        ),
        SeedOrder(
            "O3", LocalTime.of(16, 59),
            listOf(line("iced_tea", 3, "large"), line("chicken_sandwich", 2)),
            "DEVS10", SeedPayment.Split(cardAmount = Money.taka(500)),
        ),
        SeedOrder(
            "O4", LocalTime.of(17, 0),
            listOf(
                line("americano", 1, "large", "oat" to 1, "extra_shot" to 2, "hazelnut" to 1),
                line("veg_wrap", 2),
                line("brownie", 1),
                line("croissant", 2),
            ),
            null, SeedPayment.Card,
        ),
        SeedOrder(
            "O5", LocalTime.of(11, 20),
            listOf(line("latte", 1, "regular", "almond" to 1), line("veg_wrap", 1)),
            "DEVS10", SeedPayment.Cash,
        ),
        SeedOrder(
            "O6", LocalTime.of(15, 45),
            listOf(line("croissant", 6), line("americano", 2, "regular")),
            null, SeedPayment.Cash,
        ),
    )
}
