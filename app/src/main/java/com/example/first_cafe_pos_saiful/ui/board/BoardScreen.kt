package com.example.first_cafe_pos_saiful.ui.board

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.first_cafe_pos_saiful.ui.common.money

@Composable
fun BoardScreen(vm: BoardViewModel = hiltViewModel()) {
    val cards by vm.cards.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        Text("Live order board (fake WebSocket)", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            BoardColumn.entries.forEach { column ->
                val inColumn = cards.filter { it.column == column }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("${column.name} (${inColumn.size})", fontWeight = FontWeight.Bold)
                    inColumn.forEach { c ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(6.dp)) {
                                Text(c.order.receiptNo.takeLast(13), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                Text(money(c.order.payable), style = MaterialTheme.typography.bodySmall)
                                if (c.viaSocket) Text("via socket", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}
