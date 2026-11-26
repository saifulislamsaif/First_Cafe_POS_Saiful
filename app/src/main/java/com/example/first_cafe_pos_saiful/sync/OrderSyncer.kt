package com.example.first_cafe_pos_saiful.sync

import com.example.cafepos.core.api.PosApi
import com.example.cafepos.core.time.DeviceClock
import com.example.cafepos.core.time.ServerTimeKeeper
import com.example.first_cafe_pos_saiful.AppConfig
import com.example.first_cafe_pos_saiful.data.db.OrderDao
import com.example.first_cafe_pos_saiful.data.db.SyncStatus
import com.example.first_cafe_pos_saiful.data.repo.OrderRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

enum class SyncOutcome { DONE, RETRY }

/**
 * Uploads PENDING_SYNC orders strictly in creation (localId) order. On a retryable failure it stops, so a later
 * order never overtakes an earlier one. After [AppConfig.MAX_SYNC_ATTEMPTS] failures an order becomes FAILED and
 * leaves the queue (it stays visible with Retry) so one bad order cannot block the till forever.
 */
@Singleton
class OrderSyncer @Inject constructor(
    private val api: PosApi,
    private val orderDao: OrderDao,
    private val orders: OrderRepository,
    private val timeKeeper: ServerTimeKeeper,
    private val device: DeviceClock,
) {
    private val mutex = Mutex()

    suspend fun syncPending(): SyncOutcome = mutex.withLock {
        while (true) {
            val order = orderDao.pendingSync().firstOrNull() ?: return SyncOutcome.DONE
            val dto = orders.toDto(order)
            try {
                val start = device.elapsedRealtime()
                val response = api.postOrder(dto) // same clientOrderId on every retry -> idempotent
                timeKeeper.onServerTime(response.serverTime, start, device.elapsedRealtime())
                orderDao.markSynced(order.localId, response.serverOrderNo, response.serverTime)
            } catch (e: CancellationException) {
                throw e // worker stopped: not a failed attempt
            } catch (e: Exception) {
                val attempts = order.syncAttempts + 1
                val message = e.message ?: e.javaClass.simpleName
                if (attempts >= AppConfig.MAX_SYNC_ATTEMPTS) {
                    orderDao.markSyncFailure(order.localId, SyncStatus.FAILED, attempts, message)
                    continue // out of the queue; next order may go
                }
                orderDao.markSyncFailure(order.localId, SyncStatus.PENDING_SYNC, attempts, message)
                return SyncOutcome.RETRY
            }
        }
        @Suppress("UNREACHABLE_CODE")
        SyncOutcome.DONE
    }
}
