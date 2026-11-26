package com.example.cafepos.core.catalog

import kotlinx.serialization.Serializable

/** What the cashier picked for one item. [options] maps option id -> quantity. */
@Serializable
data class Selection(
    val productId: String,
    val sizeId: String? = null,
    val options: Map<String, Int> = emptyMap(),
) {
    /** Options with a positive quantity. */
    val chosen: Map<String, Int> get() = options.filterValues { it > 0 }
}

/** [ruleId] is the group id, rule id, or "size" / "product" / "option" for structural problems. */
@Serializable
data class Violation(val ruleId: String, val message: String)

object ViolationIds {
    const val SIZE = "size"
    const val PRODUCT = "product"
    const val OPTION = "option"
    const val QUANTITY = "quantity"
}

/**
 * Returns every violation of [selection] against [product] and [catalog] (not just the first).
 * Pure function: no I/O, no Android.
 */
fun validate(selection: Selection, product: Product, catalog: Catalog): List<Violation> {
    val violations = mutableListOf<Violation>()

    if (selection.productId != product.id) {
        violations += Violation(ViolationIds.PRODUCT, "Selection is for ${selection.productId}, not ${product.name}")
    }

    // Size: products that have sizes need exactly one; products without sizes take none.
    if (product.sizes.isNotEmpty()) {
        when {
            selection.sizeId == null -> violations += Violation(ViolationIds.SIZE, "${product.name}: a size is required")
            product.size(selection.sizeId) == null ->
                violations += Violation(ViolationIds.SIZE, "${product.name}: unknown size ${selection.sizeId}")
        }
    } else if (selection.sizeId != null) {
        violations += Violation(ViolationIds.SIZE, "${product.name} has no sizes")
    }

    selection.options.filterValues { it < 0 }.keys.forEach { optionId ->
        violations += Violation(ViolationIds.QUANTITY, "${catalog.optionName(optionId)}: quantity cannot be negative")
    }

    val chosen = selection.chosen

    // Every chosen option must exist and belong to a group this product lists.
    chosen.keys.forEach { optionId ->
        val group = catalog.groupOfOption(optionId)
        when {
            group == null -> violations += Violation(ViolationIds.OPTION, "Unknown option $optionId")
            group.id !in product.groupIds ->
                violations += Violation(group.id, "${product.name} does not take ${group.name} (${catalog.optionName(optionId)})")
        }
    }

    // Group limits, only for groups that apply to this product.
    product.groupIds.forEach { groupId ->
        val group = catalog.group(groupId) ?: return@forEach
        val inGroup = group.options.mapNotNull { opt -> chosen[opt.id]?.let { opt to it } }
        val units = inGroup.sumOf { it.second }
        val distinct = inGroup.size

        if (units < group.min) {
            violations += Violation(group.id, "${group.name}: choose at least ${group.min} (selected $units)")
        }
        group.max?.let { max ->
            if (units > max) violations += Violation(group.id, "${group.name}: max $max (selected $units)")
        }
        group.maxDistinct?.let { maxDistinct ->
            if (distinct > maxDistinct) {
                violations += Violation(group.id, "${group.name}: at most $maxDistinct different (selected $distinct)")
            }
        }
        group.maxPerOption?.let { maxPer ->
            inGroup.filter { it.second > maxPer }.forEach { (opt, qty) ->
                violations += Violation(group.id, "${group.name}: ${opt.name} at most $maxPer (selected $qty)")
            }
        }
    }

    // Cross-option rules.
    catalog.rules.forEach { rule ->
        when (rule) {
            is Rule.Requires -> if (rule.option in chosen && rule.anyOf.none { it in chosen }) {
                val names = rule.anyOf.joinToString(" or ") { catalog.optionName(it) }
                violations += Violation(rule.id, "${catalog.optionName(rule.option)} requires $names (${rule.id})")
            }
            is Rule.Excludes -> if (rule.option in chosen) {
                val clashes = rule.excluded.filter { it in chosen }
                if (clashes.isNotEmpty()) {
                    val names = clashes.joinToString(", ") { catalog.optionName(it) }
                    violations += Violation(rule.id, "${catalog.optionName(rule.option)} excludes $names (${rule.id})")
                }
            }
        }
    }

    return violations
}

/** Convenience: looks the product up in the catalog first. */
fun validate(selection: Selection, catalog: Catalog): List<Violation> {
    val product = catalog.product(selection.productId)
        ?: return listOf(Violation(ViolationIds.PRODUCT, "Unknown product ${selection.productId}"))
    return validate(selection, product, catalog)
}
