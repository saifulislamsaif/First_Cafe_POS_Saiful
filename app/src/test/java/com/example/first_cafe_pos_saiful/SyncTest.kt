package com.example.first_cafe_pos_saiful

import com.example.cafepos.core.api.ForcedFailure
import com.example.first_cafe_pos_saiful.data.db.SyncStatus
import com.example.first_cafe_pos_saiful.payment.OpenCheckoutResult
import com.example.first_cafe_pos_saiful.sync.OrderSyncer
import com.example.first_cafe_pos_saiful.sync.SyncOutcome
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncTest {
    private val env = TestEnv()
    private val orderDao = env.db.orderDao()

    @After fun tearDown() = env.close()

    private suspend fun sale(amount: Long = 10_000): String {
        val id = (env.coordinator.openCheckout(TestEnv.singleItem, null) as OpenCheckoutResult.Opened).clientId
        env.coordinator.payCash(id, amount)
        return id
    }

    @Test fun `TC-14 three sales offline are saved at once, then sent in creation order`() = runBlocking {
        env.useSingleItemCatalog(10_000)
        env.fakeApi.simulateOffline = true
        val ids = listOf(sale(), sale(), sale())
        assertEquals(List(3) { SyncStatus.PENDING_SYNC }, ids.map { orderDao.orderByClientId(it)!!.syncStatus })

        assertEquals(SyncOutcome.RETRY, env.syncer.syncPending())
        assertEquals(listOf(1, 0, 0), ids.map { orderDao.orderByClientId(it)!!.syncAttempts }) // stops at the head
        assertEquals(0, env.fakeApi.storedOrders().size)

        env.fakeApi.simulateOffline = false // network returns
        assertEquals(SyncOutcome.DONE, env.syncer.syncPending())
        assertEquals(List(3) { SyncStatus.SYNCED }, ids.map { orderDao.orderByClientId(it)!!.syncStatus })
        assertEquals(ids, env.fakeApi.storedOrders().map { it.clientOrderId }) // creation order
        assertEquals(3, env.fakeApi.storedOrders().size)
    }

    @Test fun `TC-15 server saved, app killed before the response - relaunch gets duplicate, one server order`() = runBlocking {
        env.useSingleItemCatalog(10_000)
        val id = sale()
        env.fakeApi.forceFailures(1, ForcedFailure.RESPONSE_LOST_AFTER_SAVE)
        assertEquals(SyncOutcome.RETRY, env.syncer.syncPending())
        assertEquals(1, env.fakeApi.storedOrders().size)
        assertEquals(SyncStatus.PENDING_SYNC, orderDao.orderByClientId(id)!!.syncStatus)

        // Relaunch: a brand-new syncer (new process) on the same DB.
        val relaunched = OrderSyncer(env.api, orderDao, env.orders, env.timeKeeper, env.device)
        assertEquals(SyncOutcome.DONE, relaunched.syncPending())
        assertTrue(env.api.responses.last().duplicate)
        assertEquals(1, env.fakeApi.storedOrders().size)
        val order = orderDao.orderByClientId(id)!!
        assertEquals(SyncStatus.SYNCED, order.syncStatus)
        assertEquals(env.fakeApi.storedOrders().single().serverOrderNo, order.serverOrderNo)
    }

    @Test fun `HTTP 500 after save - retry is a duplicate, still one server order`() = runBlocking {
        env.useSingleItemCatalog(10_000)
        val id = sale()
        env.fakeApi.forceFailures(1, ForcedFailure.HTTP_500_AFTER_SAVE)
        assertEquals(SyncOutcome.RETRY, env.syncer.syncPending())
        assertEquals(SyncOutcome.DONE, env.syncer.syncPending())
        assertTrue(env.api.responses.last().duplicate)
        assertEquals(1, env.fakeApi.storedOrders().size)
        assertEquals(SyncStatus.SYNCED, orderDao.orderByClientId(id)!!.syncStatus)
    }

    @Test fun `TC-16 five failures - FAILED, visible, nothing lost, Retry works`() = runBlocking {
        env.useSingleItemCatalog(10_000)
        val id = sale()
        val localId = orderDao.orderByClientId(id)!!.localId
        env.fakeApi.forceFailures(5)
        repeat(4) { assertEquals(SyncOutcome.RETRY, env.syncer.syncPending()) }
        assertEquals(SyncOutcome.DONE, env.syncer.syncPending()) // 5th failure: FAILED, leaves the queue

        val failed = orderDao.order(localId)!!
        assertEquals(SyncStatus.FAILED, failed.syncStatus)
        assertEquals(5, failed.syncAttempts)
        assertTrue(env.orders.observeAll().first().any { it.localId == localId }) // still visible
        assertEquals(1, orderDao.lines(localId).size)
        assertEquals(1, orderDao.payments(localId).size)

        assertTrue(env.orders.retry(localId))
        assertEquals(SyncStatus.PENDING_SYNC, orderDao.order(localId)!!.syncStatus)
        assertEquals(0, orderDao.order(localId)!!.syncAttempts)
        assertEquals(SyncOutcome.DONE, env.syncer.syncPending())
        assertEquals(SyncStatus.SYNCED, orderDao.order(localId)!!.syncStatus)
        assertEquals(1, env.fakeApi.storedOrders().size)
    }

    @Test fun `a FAILED order does not block the orders after it`() = runBlocking {
        env.useSingleItemCatalog(10_000)
        val first = sale()
        env.fakeApi.forceFailures(5)
        repeat(4) { env.syncer.syncPending() }
        val second = sale()
        assertEquals(SyncOutcome.DONE, env.syncer.syncPending())
        assertEquals(SyncStatus.FAILED, orderDao.orderByClientId(first)!!.syncStatus)
        assertEquals(SyncStatus.SYNCED, orderDao.orderByClientId(second)!!.syncStatus)
    }

    @Test fun `sync responses re-anchor server time`() = runBlocking {
        env.useSingleItemCatalog(10_000)
        sale()
        env.fakeApi.setServerTime(dhaka("2026-11-25T10:00"))
        env.syncer.syncPending()
        assertEquals(dhaka("2026-11-25T10:00"), env.timeKeeper.nowMillis())
    }
}
