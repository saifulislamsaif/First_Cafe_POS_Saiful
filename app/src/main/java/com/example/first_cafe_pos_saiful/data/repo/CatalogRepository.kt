package com.example.first_cafe_pos_saiful.data.repo

import com.example.cafepos.core.api.PosApi
import com.example.cafepos.core.catalog.Catalog
import com.example.cafepos.core.catalog.PosJson
import com.example.cafepos.core.time.DeviceClock
import com.example.cafepos.core.time.ServerTimeKeeper
import com.example.first_cafe_pos_saiful.data.db.CatalogCacheEntity
import com.example.first_cafe_pos_saiful.data.db.CatalogDao
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

sealed interface CatalogSyncState {
    data object Idle : CatalogSyncState
    data object Loading : CatalogSyncState
    data class Error(val message: String, val attempt: Int) : CatalogSyncState
}

/** Catalog from the API, cached in Room so the till works offline. Every response also re-anchors server time. */
@Singleton
class CatalogRepository @Inject constructor(
    private val api: PosApi,
    private val dao: CatalogDao,
    private val timeKeeper: ServerTimeKeeper,
    private val device: DeviceClock,
) {
    private val _state = MutableStateFlow<CatalogSyncState>(CatalogSyncState.Idle)
    val syncState: StateFlow<CatalogSyncState> = _state

    val catalog: Flow<Catalog?> = dao.observe()
        .map { it?.json }
        .distinctUntilChanged()
        .map { json -> json?.let { decode(it) } }

    suspend fun current(): Catalog? = dao.get()?.let { decode(it.json) }

    suspend fun refresh(): Catalog {
        _state.value = CatalogSyncState.Loading
        val start = device.elapsedRealtime()
        val response = api.getCatalog()
        val end = device.elapsedRealtime()
        timeKeeper.onServerTime(response.serverTime, start, end)
        dao.upsert(CatalogCacheEntity(version = response.version, json = PosJson.encodeToString(Catalog.serializer(), response.catalog), fetchedAtServer = response.serverTime))
        _state.value = CatalogSyncState.Idle
        return response.catalog
    }

    /** Retries with backoff (1 s .. 30 s) until one call succeeds. */
    suspend fun refreshUntilSuccess() {
        var attempt = 0
        var backoff = 1_000L
        while (true) {
            attempt++
            try {
                refresh()
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = CatalogSyncState.Error(e.message ?: e.javaClass.simpleName, attempt)
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(30_000)
            }
        }
    }

    private fun decode(json: String): Catalog = PosJson.decodeFromString(Catalog.serializer(), json)
}
