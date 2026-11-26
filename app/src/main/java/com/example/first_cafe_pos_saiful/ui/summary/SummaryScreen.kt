package com.example.first_cafe_pos_saiful.ui.summary

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cafepos.core.seed.SeedOrders
import com.example.first_cafe_pos_saiful.ui.common.AmountRow
import com.example.first_cafe_pos_saiful.ui.common.money

@Composable
fun SummaryScreen(vm: SummaryViewModel = hiltViewModel()) {
    val day by vm.day.collectAsStateWithLifecycle()
    val summary by vm.summary.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Sales summary (server business day)", style = MaterialTheme.typography.titleMedium)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { vm.shift(-1) }) { Text("◀") }
            Text(day ?: "…", style = MaterialTheme.typography.titleLarge)
            OutlinedButton(onClick = { vm.shift(1) }) { Text("▶") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = vm::today) { Text("Today") }
            OutlinedButton(onClick = { vm.setDay(SeedOrders.DAY.toString()) }) { Text("Seed day") }
        }
        summary?.let { s ->
            Card { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                AmountRow("Total payable", money(s.totalPayable) + " BDT", bold = true)
                AmountRow("Orders", s.orderCount.toString())
                AmountRow("Top item (units)", s.topItem?.let { "${it.productName} · ${it.units}" } ?: "-")
                AmountRow("Cash total", money(s.cashTotal))
                AmountRow("Card total", money(s.cardTotal))
                AmountRow("Not yet synced", s.unsyncedCount.toString())
            } }
            Text("Live from Room: updates the moment a sale is saved. Split payments count by their parts; free bakery units count as sold.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
