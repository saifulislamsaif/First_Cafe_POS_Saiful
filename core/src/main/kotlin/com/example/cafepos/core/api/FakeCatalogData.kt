package com.example.cafepos.core.api

import com.example.cafepos.core.catalog.Catalog
import com.example.cafepos.core.catalog.ModifierGroup
import com.example.cafepos.core.catalog.ModifierOption
import com.example.cafepos.core.catalog.OrderDiscount
import com.example.cafepos.core.catalog.Product
import com.example.cafepos.core.catalog.Promotion
import com.example.cafepos.core.catalog.Rule
import com.example.cafepos.core.catalog.Size

/**
 * Server-side data: the Appendix A catalog. This is the ONLY place these ids and prices exist;
 * the engine and the UI read them from whatever catalog the API returns.
 */
object FakeCatalogData {
    val VERSIONS = setOf(1, 2)

    fun forVersion(version: Int): Catalog = when (version) {
        1 -> v1
        2 -> v2
        else -> error("Unknown catalog version $version")
    }

    private fun bdt(v: Long) = v * 100

    private val regularLarge = { large: Long -> listOf(Size("regular", "Regular", 0), Size("large", "Large", bdt(large))) }

    val v1: Catalog = Catalog(
        version = 1,
        timeZone = "Asia/Dhaka",
        currency = "BDT",
        vatBasisPoints = 500,
        products = listOf(
            Product("americano", "Americano", "BEVERAGE", bdt(180), regularLarge(40), listOf("milk", "shots", "syrup")),
            Product("latte", "Latte", "BEVERAGE", bdt(220), regularLarge(50), listOf("milk", "shots", "syrup")),
            Product("iced_tea", "Iced Tea", "BEVERAGE", bdt(120), regularLarge(30), listOf("syrup")),
            Product("chicken_sandwich", "Chicken Sandwich", "FOOD", bdt(320)),
            Product("veg_wrap", "Veg Wrap", "FOOD", bdt(260)),
            Product("croissant", "Croissant", "BAKERY", bdt(150)),
            Product("brownie", "Brownie", "BAKERY", bdt(120)),
        ),
        modifierGroups = listOf(
            ModifierGroup("milk", "Milk", max = 1, options = listOf(ModifierOption("oat", "Oat", bdt(60)), ModifierOption("almond", "Almond", bdt(70)))),
            ModifierGroup("shots", "Shots", max = 2, options = listOf(ModifierOption("extra_shot", "Extra shot", bdt(50)))),
            ModifierGroup(
                "syrup", "Syrup", maxDistinct = 2, maxPerOption = 1,
                options = listOf(ModifierOption("vanilla", "Vanilla", bdt(30)), ModifierOption("caramel", "Caramel", bdt(30)), ModifierOption("hazelnut", "Hazelnut", bdt(35))),
            ),
        ),
        rules = listOf(
            Rule.Requires("R1", option = "hazelnut", anyOf = listOf("oat", "almond")),
            Rule.Excludes("R2", option = "almond", excluded = listOf("caramel")),
        ),
        promotions = listOf(
            Promotion.CheapestFree("P1", "Bakery 3-for-2", category = "BAKERY", groupSize = 3),
            Promotion.HappyHour("P2", "Happy hour 10%", category = "BEVERAGE", percentBp = 1000, start = "15:00:00", end = "17:00:00"),
        ),
        orderDiscounts = listOf(
            OrderDiscount.Threshold("T1", "80 BDT off 1,000+", minSubtotal = bdt(1000), amountOff = bdt(80)),
            OrderDiscount.Coupon("C1", "DEVS10 10% (max 120)", code = "DEVS10", percentBp = 1000, cap = bdt(120), validUntil = "2026-12-01T00:00"),
        ),
    )

    /** Test hook: version 2, Latte base becomes 240. */
    val v2: Catalog = v1.copy(
        version = 2,
        products = v1.products.map { if (it.id == "latte") it.copy(basePrice = bdt(240)) else it },
    )
}
