package com.example.first_cafe_pos_saiful.ui.orders

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.first_cafe_pos_saiful.data.db.SyncStatus
import com.example.first_cafe_pos_saiful.data.repo.OrderRepository
import com.example.first_cafe_pos_saiful.ui.common.AmountRow
import com.example.first_cafe_pos_saiful.ui.common.formatDateTime
import com.example.first_cafe_pos_saiful.ui.common.money

fun syncColor(status: SyncStatus): Color = when (status) {
    SyncStatus.PENDING_SYNC -> Color(0xFFE08A00)
    SyncStatus.SYNCED -> Color(0xFF2E7D32)
    SyncStatus.FAILED -> Color(0xFFC62828)
}

fun syncLabel(status: SyncStatus, attempts: Int, serverNo: String?): String = when (status) {
    SyncStatus.PENDING_SYNC -> if (attempts == 0) "Waiting to sync" else "Waiting to sync (attempt $attempts failed)"
    SyncStatus.SYNCED -> "Synced $serverNo"
    SyncStatus.FAILED -> "Sync failed after $attempts attempts"
}

@Composable
fun OrdersScreen(vm: OrdersViewModel = hiltViewModel()) {
    val orders by vm.orderList.collectAsStateWithLifecycle()
    val zone by vm.timeZone.collectAsStateWithLifecycle()
    val detail by vm.detail.collectAsStateWithLifecycle()

    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Text("Orders (${orders.size}) — newest first, nothing is ever deleted", style = MaterialTheme.typography.titleMedium) }
        items(orders, key = { it.localId }) { o ->
            Card(Modifier.fillMaxWidth().clickable { vm.open(o.localId) }) {
                Column(Modifier.padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(o.receiptNo, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Text(money(o.payable) + " BDT", fontWeight = FontWeight.Bold)
                    }
                    Text(formatDateTime(o.createdAtServer, zone) + " · v${o.catalogVersion}" + if (o.timeSource.name != "SERVER") " · time ${o.timeSource}" else "", style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(syncLabel(o.syncStatus, o.syncAttempts, o.serverOrderNo), Modifier.weight(1f), color = syncColor(o.syncStatus))
                        if (o.syncStatus == SyncStatus.FAILED) Button(onClick = { vm.retry(o.localId) }) { Text("Retry") }
                    }
                    o.lastSyncError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }

    detail?.let { d ->
        AlertDialog(
            onDismissRequest = vm::close,
            confirmButton = { TextButton(onClick = vm::close) { Text("Close") } },
            title = { Text(d.order.receiptNo) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("Client id ${d.order.clientId}", style = MaterialTheme.typography.bodySmall)
                    d.lines.forEach { l ->
                        val mods = OrderRepository.decodeModifiers(l.modifiersJson).joinToString("") { m -> ", ${m.name}" + if (m.quantity > 1) " x${m.quantity}" else "" }
                        AmountRow("${l.productName}${l.sizeName?.let { " $it" } ?: ""}$mods ${money(l.unitPrice)} x ${l.quantity}" + if (l.freeUnits > 0) " (${l.freeUnits} free)" else "", money(l.lineTotal))
                    }
                    AmountRow("Lines total", money(d.order.linesTotal))
                    OrderRepository.decodePromotions(d.order.promotionsJson).forEach { AmountRow(it.id, "-" + money(it.amount)) }
                    AmountRow("Subtotal", money(d.order.subtotal))
                    AmountRow("Discount ${d.order.discountId ?: ""}", "-" + money(d.order.discountAmount))
                    AmountRow("VAT", money(d.order.vat))
                    AmountRow("Payable", money(d.order.payable), bold = true)
                    d.payments.forEach { p -> AmountRow("${p.method}" + (p.change?.let { " (change ${money(it)})" } ?: ""), money(p.amount)) }
                }
            },
        )
    }
}
