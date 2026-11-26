package com.example.first_cafe_pos_saiful.ui.debug

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cafepos.core.api.ForcedFailure
import com.example.first_cafe_pos_saiful.ui.common.formatDateTime

@Composable
fun DebugScreen(snackbar: SnackbarHostState, vm: DebugViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var serverTime by rememberSaveable { mutableStateOf("2026-11-20 15:30") }
    LaunchedEffect(Unit) { vm.messageFlow.collect { snackbar.showSnackbar(it) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Fake server test hooks", style = MaterialTheme.typography.titleMedium)
        Card { Column(Modifier.padding(12.dp)) {
            Text("App's server time: ${formatDateTime(s.appServerTime, s.timeZone)} (${s.timeSource})")
            Text("Fake server clock: ${formatDateTime(s.fakeServerTime, s.timeZone)}")
            Text("Device clock: ${formatDateTime(s.deviceTime, s.timeZone)}  ← ignored for business logic")
            Text("Catalog: cached v${s.cachedCatalogVersion ?: "-"}, server v${s.serverCatalogVersion}")
            Text("Orders stored on server: ${s.serverOrderCount}")
        } }

        Card { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Server time", fontWeight = FontWeight.Bold)
            OutlinedTextField(serverTime, { serverTime = it }, label = { Text("yyyy-MM-dd HH:mm (server zone)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { vm.setServerTime(serverTime) }) { Text("Set + re-sync") }
                OutlinedButton(onClick = vm::refreshCatalog) { Text("Re-sync time/catalog") }
            }
        } }

        Card { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Network & failures", fontWeight = FontWeight.Bold)
            ToggleRow("Simulate offline (all API calls fail)", s.offline, vm::setOffline)
            ToggleRow("Random failures (20% IO, 10% 500-after-save)", s.randomFailures, vm::setRandomFailures)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { vm.force(ForcedFailure.IO_BEFORE_SAVE, 5) }) { Text("Fail next 5") }
                OutlinedButton(onClick = { vm.force(ForcedFailure.HTTP_500_AFTER_SAVE, 1) }) { Text("500 after save") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { vm.force(ForcedFailure.RESPONSE_LOST_AFTER_SAVE, 1) }) { Text("Lose response") }
                OutlinedButton(onClick = vm::clearForced) { Text("Clear forced") }
            }
        } }

        Card { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Catalog & sync", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { vm.setCatalogVersion(2) }) { Text("Bump to v2") }
                OutlinedButton(onClick = { vm.setCatalogVersion(1) }) { Text("Back to v1") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = vm::syncNow) { Text("Sync now") }
                OutlinedButton(onClick = vm::retryAllFailed) { Text("Retry all failed") }
            }
        } }
        Text("Card terminal test amounts: ending in 13 → declined, 77 → no callback (approved), 55 → duplicate callback.",
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
