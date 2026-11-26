package com.example.first_cafe_pos_saiful.ui.sell

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.first_cafe_pos_saiful.data.repo.CatalogSyncState
import com.example.first_cafe_pos_saiful.ui.common.BreakdownView
import com.example.first_cafe_pos_saiful.ui.common.formatDateTime
import com.example.first_cafe_pos_saiful.ui.common.money

@Composable
fun SellScreen(snackbar: SnackbarHostState, onGoToPayment: (String) -> Unit, vm: SellViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var configuring by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        vm.eventFlow.collect { e ->
            when (e) {
                is SellEvent.GoToPayment -> onGoToPayment(e.clientId)
                is SellEvent.Message -> snackbar.showSnackbar(e.text)
            }
        }
    }

    val catalog = state.catalog
    if (catalog == null) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
            Text("Loading catalog from server…")
            (state.catalogState as? CatalogSyncState.Error)?.let {
                Text("Attempt ${it.attempt} failed: ${it.message}. Retrying.", color = MaterialTheme.colorScheme.error)
                TextButton(onClick = vm::retryCatalog) { Text("Retry now") }
            }
        }
        return
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Spacer(Modifier.height(6.dp))
            state.now?.let { Text("Server time ${formatDateTime(it.epochMillis, catalog.timeZone)} (${it.source}) · catalog v${catalog.version}", style = MaterialTheme.typography.bodySmall) }
        }
        state.openSession?.let { open ->
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Payment in progress · ${money(open.payable)} BDT", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Button(onClick = { onGoToPayment(open.clientId) }) { Text("Resume") }
                    }
                }
            }
        }
        catalog.products.groupBy { it.category }.forEach { (category, products) ->
            item { Text(category, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 6.dp)) }
            products.chunked(2).forEach { row ->
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { p ->
                            Card(Modifier.weight(1f).clickable { configuring = p.id }) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(p.name, fontWeight = FontWeight.Bold)
                                    Text("from ${money(p.basePrice)}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        item { HorizontalDivider(Modifier.padding(vertical = 6.dp)); Text("Cart", style = MaterialTheme.typography.titleMedium) }
        if (state.cart.isEmpty()) item { Text("Tap a product to add it.") }
        itemsIndexed(state.cart) { index, line ->
            val product = catalog.product(line.selection.productId)
            val desc = buildString {
                append(product?.name ?: line.selection.productId)
                line.selection.sizeId?.let { append(" ").append(product?.size(it)?.name ?: it) }
                line.selection.chosen.forEach { (id, q) -> append(", ").append(catalog.optionName(id)); if (q > 1) append(" x$q") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(desc, Modifier.weight(1f))
                TextButton(onClick = { vm.changeQuantity(index, -1) }) { Text("−") }
                Text("${line.quantity}")
                TextButton(onClick = { vm.changeQuantity(index, +1) }) { Text("+") }
                TextButton(onClick = { vm.remove(index) }) { Text("✕") }
            }
        }
        item {
            OutlinedTextField(value = state.coupon, onValueChange = vm::setCoupon, label = { Text("Coupon") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        }
        item {
            when (val p = state.preview) {
                CartPreview.Empty -> Unit
                is CartPreview.Invalid -> p.messages.forEach { Text(it, color = MaterialTheme.colorScheme.error) }
                is CartPreview.Priced -> Card { Column(Modifier.padding(10.dp)) { BreakdownView(p.breakdown) } }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = vm::clearCart, enabled = state.cart.isNotEmpty()) { Text("Clear") }
                Button(
                    onClick = vm::checkout,
                    enabled = state.preview is CartPreview.Priced && !state.busy,
                    modifier = Modifier.weight(1f),
                ) { Text("Checkout") }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    configuring?.let { id ->
        val product = catalog.product(id)
        if (product == null) configuring = null else ProductDialog(product, catalog, onDismiss = { configuring = null }) { sel, qty ->
            vm.add(sel, qty)
            configuring = null
        }
    }
}
