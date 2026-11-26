package com.example.cafepos.core.catalog

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The whole menu, served by the API. Engine and UI only ever read ids, prices and limits from here.
 * Money is poisha, percentages are basis points, local times are in [timeZone].
 */
@Serializable
data class Catalog(
    val version: Int,
    val timeZone: String,
    val currency: String = "BDT",
    val vatBasisPoints: Int,
    val products: List<Product>,
    val modifierGroups: List<ModifierGroup>,
    val rules: List<Rule> = emptyList(),
    val promotions: List<Promotion> = emptyList(),
    val orderDiscounts: List<OrderDiscount> = emptyList(),
) {
    fun product(id: String): Product? = products.firstOrNull { it.id == id }
    fun group(id: String): ModifierGroup? = modifierGroups.firstOrNull { it.id == id }
    fun groupOfOption(optionId: String): ModifierGroup? = modifierGroups.firstOrNull { g -> g.options.any { it.id == optionId } }
    fun option(optionId: String): ModifierOption? = modifierGroups.asSequence().flatMap { it.options }.firstOrNull { it.id == optionId }
    fun optionName(optionId: String): String = option(optionId)?.name ?: optionId
}

@Serializable
data class Product(
    val id: String,
    val name: String,
    val category: String,
    val basePrice: Long,
    val sizes: List<Size> = emptyList(),
    val groupIds: List<String> = emptyList(),
) {
    fun size(id: String): Size? = sizes.firstOrNull { it.id == id }
}

@Serializable
data class Size(val id: String, val name: String, val price: Long)

/**
 * Limits are all optional. [max] = total units across the group, [maxDistinct] = number of different options,
 * [maxPerOption] = units of any single option, [min] = minimum total units (0 = optional group).
 */
@Serializable
data class ModifierGroup(
    val id: String,
    val name: String,
    val min: Int = 0,
    val max: Int? = null,
    val maxDistinct: Int? = null,
    val maxPerOption: Int? = null,
    val options: List<ModifierOption>,
)

@Serializable
data class ModifierOption(val id: String, val name: String, val price: Long)

@Serializable
sealed class Rule {
    abstract val id: String

    /** [option] needs at least one of [anyOf]. */
    @Serializable
    @SerialName("requires")
    data class Requires(override val id: String, val option: String, val anyOf: List<String>) : Rule()

    /** [option] cannot be combined with any of [excluded]. */
    @Serializable
    @SerialName("excludes")
    data class Excludes(override val id: String, val option: String, val excluded: List<String>) : Rule()
}

/** Line-level promotions, applied before the subtotal (step 2 and 3). */
@Serializable
sealed class Promotion {
    abstract val id: String
    abstract val name: String

    /** For every [groupSize] units of [category] in the whole order, the cheapest unit is free. */
    @Serializable
    @SerialName("cheapest_free")
    data class CheapestFree(
        override val id: String,
        override val name: String,
        val category: String,
        val groupSize: Int,
    ) : Promotion()

    /** [percentBp] off every [category] line total when local server time is in [start, end). Times are "HH:mm[:ss]". */
    @Serializable
    @SerialName("happy_hour")
    data class HappyHour(
        override val id: String,
        override val name: String,
        val category: String,
        val percentBp: Int,
        val start: String,
        val end: String,
    ) : Promotion()
}

/** Order-level discounts (step 5). Only one applies: the largest; on a tie the earliest in the list. */
@Serializable
sealed class OrderDiscount {
    abstract val id: String
    abstract val name: String

    @Serializable
    @SerialName("threshold")
    data class Threshold(
        override val id: String,
        override val name: String,
        val minSubtotal: Long,
        val amountOff: Long,
    ) : OrderDiscount()

    /** [validUntil] is an exclusive local date-time ("yyyy-MM-ddTHH:mm") in the catalog time zone. */
    @Serializable
    @SerialName("coupon")
    data class Coupon(
        override val id: String,
        override val name: String,
        val code: String,
        val percentBp: Int,
        val cap: Long? = null,
        val validUntil: String? = null,
    ) : OrderDiscount()
}

/** Shared JSON configuration for catalog, cart and wire DTOs. */
val PosJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    classDiscriminator = "type"
}
