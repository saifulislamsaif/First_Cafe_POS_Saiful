package com.example.cafepos.core

import com.example.cafepos.core.api.FakeCatalogData
import com.example.cafepos.core.catalog.Selection
import com.example.cafepos.core.pricing.CartLine
import java.time.LocalDateTime
import java.time.ZoneId

object Fixtures {
    val catalog = FakeCatalogData.v1
    private val dhaka = ZoneId.of("Asia/Dhaka")

    /** "2026-11-20T15:30" in Asia/Dhaka -> epoch millis */
    fun dhaka(text: String): Long = LocalDateTime.parse(text).atZone(dhaka).toInstant().toEpochMilli()

    /** X = Latte Large, Oat milk, Extra shot x1, Vanilla */
    val X = Selection("latte", "large", mapOf("oat" to 1, "extra_shot" to 1, "vanilla" to 1))
    /** Y = Americano Regular, Extra shot x2, Caramel */
    val Y = Selection("americano", "regular", mapOf("extra_shot" to 2, "caramel" to 1))
    /** Z = Iced Tea Large, Vanilla */
    val Z = Selection("iced_tea", "large", mapOf("vanilla" to 1))

    val croissant = Selection("croissant")
    val brownie = Selection("brownie")

    /** TC-06 order: X x2, Croissant x2, Brownie x2 */
    val tc06Lines = listOf(CartLine(X, 2), CartLine(croissant, 2), CartLine(brownie, 2))
}
