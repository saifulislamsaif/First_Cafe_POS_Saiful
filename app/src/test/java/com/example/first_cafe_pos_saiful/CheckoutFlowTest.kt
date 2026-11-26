package com.example.first_cafe_pos_saiful

import com.example.first_cafe_pos_saiful.data.db.CardAttemptEntity
import com.example.first_cafe_pos_saiful.data.db.CardAttemptStatus
import com.example.first_cafe_pos_saiful.data.db.PaymentMethod
import com.example.first_cafe_pos_saiful.data.db.SessionStatus
import com.example.first_cafe_pos_saiful.data.db.SyncStatus
import com.example.first_cafe_pos_saiful.payment.OpenCheckoutResult
import com.example.first_cafe_pos_saiful.payment.PayResult
import com.example.cafepos.core.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CheckoutFlowTest {
    private val env = TestEnv()
    private val checkoutDao = env.db.checkoutDao()
    private val orderDao = env.db.orderDao()

    @After fun tearDown() = env.close()

    private suspend fun open(cart: List<com.example.cafepos.core.pricing.CartLine>, coupon: String? = null): String =
        (env.coordinator.openCheckout(cart, coupon) as OpenCheckoutResult.Opened).clientId

    @Test fun `TC-10 card 600 approved then cash 500 - change 6, one order with two payments`() = runBlocking {
        env.loadCatalog()
        val id = open(TestEnv.tc06, "DEVS10")
        assertEquals(109_400L, checkoutDao.session(id)!!.payable)

        val (r, job) = env.coordinator.chargeCard(id, 60_000)
        assertEquals(PayResult.Ok(), r)
        job!!.join()
        assertEquals(CardAttemptStatus.APPROVED, checkoutDao.attempts(id).single().status)
        assertNull("not complete yet: 494 remaining", orderDao.orderByClientId(id))

        val cash = env.coordinator.payCash(id, 50_000)
        assertEquals(PayResult.Ok(change = 600), cash)

        val order = orderDao.orderByClientId(id)!!
        val payments = orderDao.payments(order.localId)
        assertEquals(1, orderDao.count())
        assertEquals(listOf(PaymentMethod.CARD, PaymentMethod.CASH), payments.map { it.method })
        assertEquals(listOf(60_000L, 49_400L), payments.map { it.amount })
        assertEquals(50_000L, payments[1].tendered)
        assertEquals(600L, payments[1].change)
        assertEquals("T1-20261120-0001", order.receiptNo)
        assertEquals(SyncStatus.PENDING_SYNC, order.syncStatus)
        assertEquals(SessionStatus.COMPLETED, checkoutDao.session(id)!!.status)
        assertEquals(3, orderDao.lines(order.localId).size)
        assertTrue(env.scheduler.count.get() >= 1)
    }

    @Test fun `TC-11 card 1013 declined - not paid, another tender works`() = runBlocking {
        env.useSingleItemCatalog(101_300)
        val id = open(TestEnv.singleItem)
        env.coordinator.chargeCard(id, 101_300).second!!.join()

        val attempt = checkoutDao.attempts(id).single()
        assertEquals(CardAttemptStatus.DECLINED, attempt.status)
        assertEquals("INSUFFICIENT_FUNDS", attempt.declineReason)
        assertNull(orderDao.orderByClientId(id))
        assertEquals(SessionStatus.OPEN, checkoutDao.session(id)!!.status)

        assertEquals(PayResult.Ok(change = 0), env.coordinator.payCash(id, 101_300))
        val order = orderDao.orderByClientId(id)!!
        assertEquals(listOf(PaymentMethod.CASH), orderDao.payments(order.localId).map { it.method })
    }

    @Test fun `TC-12 card 1077 - no callback, after 15 s APPROVED, order paid, attempts == 1`() = runBlocking {
        env.useSingleItemCatalog(107_700)
        val id = open(TestEnv.singleItem)
        val started = System.currentTimeMillis()
        val (_, job) = env.coordinator.chargeCard(id, 107_700)
        delay(500)
        assertEquals(CardAttemptStatus.PENDING, checkoutDao.attempts(id).single().status)
        job!!.join()
        assertTrue("waited the full 15 s", System.currentTimeMillis() - started >= 15_000)

        val attempt = checkoutDao.attempts(id).single()
        assertEquals(CardAttemptStatus.APPROVED, attempt.status)
        assertEquals(1, env.terminal.attempts(attempt.ref))
        val order = orderDao.orderByClientId(id)!!
        assertEquals(listOf(107_700L), orderDao.payments(order.localId).map { it.amount })
    }

    @Test fun `TC-13 card 1055 - two callbacks, exactly one payment and one order`() = runBlocking {
        env.useSingleItemCatalog(105_500)
        val id = open(TestEnv.singleItem)
        env.coordinator.chargeCard(id, 105_500).second!!.join()
        delay(2_000) // the duplicate callback arrives at 3 s

        assertEquals(1, env.gateway.ignoredDuplicateCallbacks.get())
        assertEquals(1, orderDao.count())
        val order = orderDao.orderByClientId(id)!!
        assertEquals(1, orderDao.payments(order.localId).size)
        assertEquals(1, env.terminal.attempts(checkoutDao.attempts(id).single().ref))
    }

    @Test fun `TC-17 rotation - the caller goes away, the charge finishes in the app scope, charged once`() = runBlocking {
        env.useSingleItemCatalog(60_000)
        val id = open(TestEnv.singleItem)
        // A ViewModel would call this from viewModelScope; cancelling that scope must not cancel the charge.
        val callerScope = CoroutineScope(Dispatchers.Default)
        val caller = callerScope.async { env.coordinator.chargeCard(id, 60_000) }
        val job = caller.await().second!!
        callerScope.cancel()      // screen destroyed
        job.join()
        val attempt = checkoutDao.attempts(id).single()
        assertEquals(CardAttemptStatus.APPROVED, attempt.status)
        assertEquals(1, env.terminal.attempts(attempt.ref))
        assertEquals(1, orderDao.count())
    }

    @Test fun `TC-17 process death while waiting - recovery queries, never charges again`() = runBlocking {
        env.useSingleItemCatalog(107_700) // no callback: the process dies during the 15 s wait
        val id = open(TestEnv.singleItem)
        env.coordinator.chargeCard(id, 107_700)
        delay(300)
        env.killProcess() // in-flight coroutine dies; DB and the (external) terminal survive

        val ref = checkoutDao.attempts(id).single().ref
        assertEquals(CardAttemptStatus.PENDING, checkoutDao.attempt(ref)!!.status)
        assertNull(orderDao.orderByClientId(id))

        env.coordinator.recover() // what PosApp.onCreate does
        env.coordinator.recover() // a second launch: still nothing new

        assertEquals(CardAttemptStatus.APPROVED, checkoutDao.attempt(ref)!!.status)
        assertEquals(1, env.terminal.attempts(ref))
        assertEquals(1, orderDao.count())
        assertEquals(SessionStatus.COMPLETED, checkoutDao.session(id)!!.status)
    }

    @Test fun `process died after saving the ref but before charge() - UNKNOWN, voided only on NOT_FOUND`() = runBlocking {
        env.useSingleItemCatalog(50_000)
        val id = open(TestEnv.singleItem)
        checkoutDao.insertAttempt(CardAttemptEntity(ref = "$id-C1", sessionClientId = id, amount = 50_000, status = CardAttemptStatus.PENDING, createdAtServer = 0))
        env.killProcess()
        env.coordinator.recover()
        assertEquals(CardAttemptStatus.UNKNOWN, checkoutDao.attempt("$id-C1")!!.status)

        // Other tenders are locked while unknown.
        assertTrue(env.coordinator.payCash(id, 50_000) is PayResult.Rejected)
        assertEquals(PayResult.Ok(), env.coordinator.markNotCharged("$id-C1"))
        assertEquals(CardAttemptStatus.VOIDED, checkoutDao.attempt("$id-C1")!!.status)
        assertEquals(0, env.terminal.attempts("$id-C1"))

        // A new attempt gets a NEW ref.
        env.coordinator.chargeCard(id, 50_000).second!!.join()
        assertEquals(listOf("$id-C1", "$id-C2"), checkoutDao.attempts(id).map { it.ref })
        assertEquals(1, orderDao.count())
    }

    @Test fun `double tap on charge - second is rejected while the first is pending`() = runBlocking {
        env.useSingleItemCatalog(60_000)
        val id = open(TestEnv.singleItem)
        val (first, job) = env.coordinator.chargeCard(id, 30_000)
        val (second, none) = env.coordinator.chargeCard(id, 30_000)
        assertEquals(PayResult.Ok(), first)
        assertTrue(second is PayResult.Rejected)
        assertNull(none)
        job!!.join()
        assertEquals(1, checkoutDao.attempts(id).size)
    }

    @Test fun `cash must cover the remaining amount and cancel is blocked once card money is taken`() = runBlocking {
        env.useSingleItemCatalog(100_000)
        val id = open(TestEnv.singleItem)
        assertTrue(env.coordinator.payCash(id, 99_999) is PayResult.Rejected)
        env.coordinator.chargeCard(id, 40_000).second!!.join()
        assertTrue(env.coordinator.cancelSale(id) is PayResult.Rejected)
        assertTrue(env.coordinator.chargeCard(id, 70_000).first is PayResult.Rejected) // exceeds remaining
        assertEquals(PayResult.Ok(change = 0), env.coordinator.payCash(id, 60_000))
    }

    @Test fun `cancel without card money keeps the session row as CANCELLED`() = runBlocking {
        env.useSingleItemCatalog(10_000)
        val id = open(TestEnv.singleItem)
        assertEquals(PayResult.Ok(), env.coordinator.cancelSale(id))
        assertEquals(SessionStatus.CANCELLED, checkoutDao.session(id)!!.status)
        assertEquals(0, orderDao.count())
    }

    @Test fun `only one sale in payment at a time`() = runBlocking {
        env.useSingleItemCatalog(10_000)
        val id = open(TestEnv.singleItem)
        assertEquals(OpenCheckoutResult.AlreadyOpen(id), env.coordinator.openCheckout(TestEnv.singleItem, null))
    }

    @Test fun `TC-09 end to end - phone clock on 19 Nov, sale belongs to 20 Nov at TC-06 price`() = runBlocking {
        env.loadCatalog() // anchors server time 20 Nov 15:30
        env.device.wall = dhaka("2026-11-19T09:00")
        val id = open(TestEnv.tc06, "DEVS10")
        val session = checkoutDao.session(id)!!
        assertEquals("2026-11-20", session.businessDay)
        assertEquals(TimeSource.SERVER, session.timeSource)
        assertEquals(109_400L, session.payable)
        env.coordinator.payCash(id, 109_400)
        assertEquals("T1-20261120-0001", orderDao.orderByClientId(id)!!.receiptNo)
    }

    @Test fun `receipt numbers - per server day sequence, never repeated, continue after seeds`() = runBlocking {
        env.seeder.seedIfNeeded() // 6 orders on 20 Nov -> 0001..0006
        env.useSingleItemCatalog(10_000)
        val a = open(TestEnv.singleItem); env.coordinator.payCash(a, 10_000)
        val b = open(TestEnv.singleItem); env.coordinator.cancelSale(b) // cancelled: consumes no number
        val c = open(TestEnv.singleItem); env.coordinator.payCash(c, 10_000)
        env.fakeApi.setServerTime(dhaka("2026-11-21T09:00"))
        env.useSingleItemCatalog(10_000) // re-fetch re-anchors the app's server time to 21 Nov
        val d = open(TestEnv.singleItem); env.coordinator.payCash(d, 10_000)

        assertEquals("T1-20261120-0007", orderDao.orderByClientId(a)!!.receiptNo)
        assertEquals("T1-20261120-0008", orderDao.orderByClientId(c)!!.receiptNo)
        assertEquals("T1-20261121-0001", orderDao.orderByClientId(d)!!.receiptNo)
    }

    @Test fun `D5 - catalog v2 after checkout does not change the frozen price`() = runBlocking {
        env.loadCatalog()
        val lines = listOf(com.example.cafepos.core.pricing.CartLine(TestEnv.X, 1))
        val id = open(lines)
        val frozen = checkoutDao.session(id)!!.payable
        env.fakeApi.setCatalogVersion(2)
        env.catalogs.refresh()
        assertEquals(2, env.catalogs.current()!!.version)
        env.coordinator.payCash(id, frozen)
        val order = orderDao.orderByClientId(id)!!
        assertEquals(1, order.catalogVersion)
        assertEquals(frozen, order.payable)
        assertEquals(41_000L, orderDao.lines(order.localId).single().unitPrice)
        assertEquals(41_000L, env.orders.toDto(order).lines.single().unitPrice)
    }
}
