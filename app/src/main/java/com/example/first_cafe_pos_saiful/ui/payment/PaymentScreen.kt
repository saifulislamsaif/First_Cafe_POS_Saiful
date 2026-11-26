package com.example.first_cafe_pos_saiful.ui.payment

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cafepos.core.money.Money
import com.example.first_cafe_pos_saiful.data.db.CardAttemptStatus
import com.example.first_cafe_pos_saiful.data.db.SessionStatus
import com.example.first_cafe_pos_saiful.ui.common.AmountRow
import com.example.first_cafe_pos_saiful.ui.common.BreakdownView
import com.example.first_cafe_pos_saiful.ui.common.money

@Composable
fun PaymentScreen(snackbar: SnackbarHostState, onDone: () -> Unit, vm: PaymentViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.messageFlow.collect { snackbar.showSnackbar(it) } }

    val session = s.session
    if (s.loading || session == null) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (s.loading) CircularProgressIndicator() else Text("Sale not found")
        }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (session.status) {
            SessionStatus.COMPLETED -> DoneCard(s, onDone)
            SessionStatus.CANCELLED -> Card { Column(Modifier.padding(12.dp)) {
                Text("Sale cancelled", style = MaterialTheme.typography.titleLarge)
                Button(onClick = onDone) { Text("Back to Sell") }
            } }
            SessionStatus.OPEN -> TenderCard(s, vm)
        }

        if (s.attempts.isNotEmpty()) {
            Card { Column(Modifier.padding(12.dp)) {
                Text("Card attempts", fontWeight = FontWeight.Bold)
                s.attempts.forEach { a ->
                    Text("${a.ref.takeLast(4)}  ${money(a.amount)}  ${a.status}" + (a.declineReason?.let { " · $it" } ?: "") + (a.authCode?.let { " · $it" } ?: "") + (a.resolvedBy?.let { " · by $it" } ?: "") + (s.terminalCharges[a.ref]?.let { " · terminal charges: $it" } ?: ""),
                        style = MaterialTheme.typography.bodySmall)
                }
            } }
        }

        s.breakdown?.let { b -> Card { Column(Modifier.padding(12.dp)) {
            Text("Frozen prices (catalog v${b.catalogVersion})", fontWeight = FontWeight.Bold)
            BreakdownView(b)
        } } }
    }
}

@Composable
private fun TenderCard(s: PaymentUiState, vm: PaymentViewModel) {
    var cardAmount by rememberSaveable { mutableStateOf("") }
    var cash by rememberSaveable { mutableStateOf("") }

    Card { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AmountRow("Payable", money(s.payable) + " BDT", bold = true)
        AmountRow("Card approved", money(s.approved))
        AmountRow("Remaining", money(s.remaining) + " BDT", bold = true)
    } }

    s.pending?.let { p ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(24.dp))
                Spacer(Modifier.size(12.dp))
                Text("Waiting for terminal… ${money(p.amount)} BDT. Do not charge again. (Up to 15 s, then the terminal is asked.)")
            }
        }
    }
    s.unknown?.let { u ->
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Card result UNKNOWN for ${money(u.amount)} BDT (${u.declineReason})", fontWeight = FontWeight.Bold)
                Text("The terminal has no record of this charge. Check the terminal screen before doing anything else.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.recheck(u.ref) }) { Text("Check again") }
                    OutlinedButton(onClick = { vm.markNotCharged(u.ref) }) { Text("Mark not charged") }
                }
            }
        }
    }

    // Card first (D4).
    Card { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("1. Card", fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(cardAmount, { cardAmount = it }, label = { Text("Card amount") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { cardAmount = Money.format(s.remaining).replace(",", "") }, enabled = !s.locked) { Text("All") }
        }
        Button(onClick = { vm.chargeCard(cardAmount); cardAmount = "" }, enabled = !s.locked && s.remaining > 0, modifier = Modifier.fillMaxWidth()) {
            Text("Charge card")
        }
    } }

    // Cash closes the sale and must cover the remaining amount.
    Card { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("2. Cash (closes the sale)", fontWeight = FontWeight.Bold)
        OutlinedTextField(cash, { cash = it }, label = { Text("Cash tendered") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
        val tendered = Money.parse(cash)
        when {
            tendered == null -> Unit
            tendered < s.remaining -> Text("Short by ${money(s.remaining - tendered)}", color = MaterialTheme.colorScheme.error)
            else -> Text("Change: ${money(tendered - s.remaining)} BDT", fontWeight = FontWeight.Bold)
        }
        Button(onClick = { vm.payCash(cash) }, enabled = !s.locked && tendered != null && tendered >= s.remaining && s.remaining > 0, modifier = Modifier.fillMaxWidth()) {
            Text("Take cash")
        }
    } }

    OutlinedButton(onClick = vm::cancel, enabled = !s.locked && s.attempts.none { it.status == CardAttemptStatus.APPROVED }) { Text("Cancel sale") }
}

@Composable
private fun DoneCard(s: PaymentUiState, onDone: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Done ✓", style = MaterialTheme.typography.headlineMedium)
            s.order?.let { o ->
                Text("Receipt ${o.receiptNo}", style = MaterialTheme.typography.titleMedium)
                AmountRow("Paid", money(o.payable) + " BDT", bold = true)
                s.payments.forEach { p ->
                    AmountRow("${p.method}" + (p.tendered?.let { " (tendered ${money(it)})" } ?: ""), money(p.amount))
                }
                s.change?.let { AmountRow("CHANGE", money(it) + " BDT", bold = true) }
                Text("Saved on this device · ${o.syncStatus}", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(4.dp))
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("New sale") }
        }
    }
}
