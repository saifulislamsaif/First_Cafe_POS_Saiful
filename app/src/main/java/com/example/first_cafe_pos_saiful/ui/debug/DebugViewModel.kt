package com.example.first_cafe_pos_saiful.ui.debug

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cafepos.core.api.FakeServerControls
import com.example.cafepos.core.api.ForcedFailure
import com.example.cafepos.core.time.DeviceClock
import com.example.cafepos.core.time.ServerTimeKeeper
import com.example.first_cafe_pos_saiful.data.repo.CatalogRepository
import com.example.first_cafe_pos_saiful.data.repo.OrderRepository
import com.example.first_cafe_pos_saiful.sync.SyncScheduler
import com.example.first_cafe_pos_saiful.ui.common.ticker
import com.example.first_cafe_pos_saiful.ui.common.zoneOrDefault
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject

data class DebugUiState(
    val appServerTime: Long = 0,
    val timeSource: String = "",
    val fakeServerTime: Long = 0,
    val deviceTime: Long = 0,
    val timeZone: String? = null,
    val cachedCatalogVersion: Int? = null,
    val serverCatalogVersion: Int = 1,
    val serverOrderCount: Int = 0,
    val offline: Boolean = false,
    val randomFailures: Boolean = true,
)

/** Test hooks from Appendix C, exposed so the reviewer can drive every scenario on a device. */
@HiltViewModel
class DebugViewModel @Inject constructor(
    private val controls: FakeServerControls,
    private val timeKeeper: ServerTimeKeeper,
    private val device: DeviceClock,
    private val catalogs: CatalogRepository,
    private val orders: OrderRepository,
    private val scheduler: SyncScheduler,
) : ViewModel() {
    private val toggles = MutableStateFlow(controls.simulateOffline to controls.randomFailuresEnabled)
    private val messages = Channel<String>(Channel.BUFFERED)
    val messageFlow = messages.receiveAsFlow()

    val state: StateFlow<DebugUiState> = combine(timeKeeper.ticker(), catalogs.catalog, toggles) { now, catalog, (offline, random) ->
        DebugUiState(
            appServerTime = now.epochMillis,
            timeSource = now.source.name,
            fakeServerTime = controls.serverNow(),
            deviceTime = device.wallTime(),
            timeZone = catalog?.timeZone,
            cachedCatalogVersion = catalog?.version,
            serverCatalogVersion = controls.catalogVersion(),
            serverOrderCount = controls.storedOrders().size,
            offline = offline,
            randomFailures = random,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DebugUiState())

    fun setOffline(value: Boolean) {
        controls.simulateOffline = value
        toggles.value = value to controls.randomFailuresEnabled
        if (!value) scheduler.enqueue()
    }

    fun setRandomFailures(value: Boolean) {
        controls.randomFailuresEnabled = value
        toggles.value = controls.simulateOffline to value
    }

    /** "2026-11-20 15:30" (catalog time zone). Then re-fetch so the app re-anchors its server time. */
    fun setServerTime(text: String) = viewModelScope.launch {
        val parsed = runCatching {
            LocalDateTime.parse(text.trim(), DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm[:ss]"))
        }.getOrNull() ?: return@launch messages.send("Use yyyy-MM-dd HH:mm")
        controls.setServerTime(parsed.atZone(zoneOrDefault(state.value.timeZone)).toInstant().toEpochMilli())
        refreshCatalog()
    }

    fun setCatalogVersion(version: Int) = viewModelScope.launch {
        controls.setCatalogVersion(version)
        refreshCatalog()
    }

    fun refreshCatalog() = viewModelScope.launch {
        runCatching { catalogs.refresh() }
            .onSuccess { messages.send("Catalog v${it.version} loaded, server time re-anchored") }
            .onFailure { messages.send("Refresh failed: ${it.message} (try again)") }
    }

    fun force(kind: ForcedFailure, count: Int) {
        controls.forceFailures(count, kind)
        viewModelScope.launch { messages.send("Next $count call(s): $kind") }
    }

    fun clearForced() = controls.clearForcedFailures()
    fun syncNow() = scheduler.enqueue()
    fun retryAllFailed() = viewModelScope.launch { messages.send("Retrying ${orders.retryAllFailed()} failed order(s)") }
}
