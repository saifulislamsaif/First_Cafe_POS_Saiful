package com.example.first_cafe_pos_saiful.ui.sell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.cafepos.core.catalog.Catalog
import com.example.cafepos.core.catalog.ModifierGroup
import com.example.cafepos.core.catalog.Product
import com.example.cafepos.core.catalog.Selection
import com.example.cafepos.core.catalog.validate
import com.example.first_cafe_pos_saiful.ui.common.money

/**
 * Builds a [Selection] from whatever the catalog says (sizes, groups, limits). Every violation from validate() is
 * listed, and "Add to order" stays disabled while any exists.
 */
@Composable
fun ProductDialog(product: Product, catalog: Catalog, onDismiss: () -> Unit, onAdd: (Selection, Int) -> Unit) {
    var sizeId by rememberSaveable(product.id) { mutableStateOf<String?>(null) }
    var options by rememberSaveable(product.id) { mutableStateOf(mapOf<String, Int>()) }
    var quantity by rememberSaveable(product.id) { mutableIntStateOf(1) }

    val selection = Selection(product.id, sizeId, options.filterValues { it > 0 })
    val violations = validate(selection, product, catalog)
    val unit = product.basePrice + (sizeId?.let { product.size(it)?.price } ?: 0) +
        selection.options.entries.sumOf { (id, q) -> (catalog.option(id)?.price ?: 0) * q }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${product.name}  ·  ${money(unit)}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (product.sizes.isNotEmpty()) {
                    Text("Size", fontWeight = FontWeight.Bold)
                    product.sizes.forEach { s ->
                        Row(
                            Modifier.fillMaxWidth().selectable(selected = sizeId == s.id, onClick = { sizeId = s.id }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = sizeId == s.id, onClick = { sizeId = s.id })
                            Text("${s.name}  +${money(s.price)}")
                        }
                    }
                }
                product.groupIds.mapNotNull { catalog.group(it) }.forEach { group ->
                    Spacer(Modifier.height(8.dp))
                    Text("${group.name}  ${limitsText(group)}", fontWeight = FontWeight.Bold)
                    group.options.forEach { opt ->
                        val qty = options[opt.id] ?: 0
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("${opt.name}  +${money(opt.price)}", Modifier.weight(1f))
                            TextButton(onClick = { options = options + (opt.id to (qty - 1).coerceAtLeast(0)) }, enabled = qty > 0) { Text("−") }
                            Text("$qty")
                            // No cap here on purpose: going over a limit shows the violation, like the tests expect.
                            TextButton(onClick = { options = options + (opt.id to qty + 1) }) { Text("+") }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Quantity", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                    TextButton(onClick = { quantity = (quantity - 1).coerceAtLeast(1) }) { Text("−") }
                    Text("$quantity")
                    TextButton(onClick = { quantity++ }) { Text("+") }
                }
                if (violations.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    violations.forEach { v ->
                        Text("• [${v.ruleId}] ${v.message}", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onAdd(selection, quantity) }, enabled = violations.isEmpty()) { Text("Add to order") }
        },
        dismissButton = { OutlinedButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun limitsText(g: ModifierGroup): String = listOfNotNull(
    g.max?.let { "max $it" },
    g.maxDistinct?.let { "max $it different" },
    g.maxPerOption?.let { "max $it each" },
    g.min.takeIf { it > 0 }?.let { "min $it" },
).joinToString(", ").let { if (it.isEmpty()) "" else "($it)" }
