package com.example.cafepos.core

import com.devsstream.terminal.LegacyCardTerminal
import com.example.cafepos.core.payment.CardPaymentGateway
import com.example.cafepos.core.payment.CardResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Uses the real, unchanged LegacyCardTerminal. */
class CardPaymentGatewayTest {
    private val terminal = LegacyCardTerminal()
    private val gateway = CardPaymentGateway(terminal)

    @Test fun `approved with a single callback`() = runBlocking {
        val r = gateway.charge(60_000, "ref-600")
        assertTrue(r is CardResult.Approved)
        assertEquals("AUTH-" + Math.abs("ref-600".hashCode() % 100000), (r as CardResult.Approved).authCode)
        assertEquals(1, terminal.attempts("ref-600"))
    }

    @Test fun `TC-11 amount 1013 is declined with INSUFFICIENT_FUNDS`() = runBlocking {
        val r = gateway.charge(101_300, "ref-1013")
        assertEquals(CardResult.Declined("INSUFFICIENT_FUNDS"), r)
        assertEquals(1, terminal.attempts("ref-1013"))
    }

    @Test fun `TC-12 amount 1077 - no callback, after 15 s queryStatus says APPROVED, charged once`() = runTest {
        // Virtual time: the 15 s timeout elapses instantly; there is no callback to race with for tail 77.
        val start = testScheduler.currentTime
        val r = gateway.charge(107_700, "ref-1077")
        assertEquals(15_000L, testScheduler.currentTime - start)
        assertTrue(r is CardResult.Approved)
        assertEquals(1, terminal.attempts("ref-1077"))
    }

    @Test fun `TC-13 amount 1055 - two callbacks, exactly one result`() = runBlocking {
        val r = gateway.charge(105_500, "ref-1055")
        assertTrue(r is CardResult.Approved)
        delay(1_500) // let the duplicate callback (at 3 s) arrive
        assertEquals(1, gateway.ignoredDuplicateCallbacks.get())
        assertEquals(1, terminal.attempts("ref-1055"))
    }

    @Test fun `cancelled while waiting - late callback is harmless and status is recoverable`() = runBlocking {
        val scope = CoroutineScope(Dispatchers.Default)
        val job = scope.async { gateway.charge(60_000, "ref-cancel") }
        delay(200)
        job.cancel()
        delay(2_500) // callback arrives after cancellation; must not crash
        assertEquals(CardResult.Approved(null), gateway.queryStatus("ref-cancel"))
        assertEquals(1, terminal.attempts("ref-cancel"))
    }

    @Test fun `queryStatus never charges and unknown ref is Unknown`() = runBlocking {
        assertEquals(CardResult.Unknown("NOT_FOUND"), gateway.queryStatus("never-charged"))
        assertEquals(0, terminal.attempts("never-charged"))
    }

    @Test fun `callbacks come from a background thread but the wrapper returns normally`() = runBlocking {
        val r = withTimeout(5_000) { gateway.charge(50_000, "ref-thread") }
        assertTrue(r is CardResult.Approved)
    }
}

class CardPaymentGatewayFailureTest {
    @Test fun `terminal throws on charge - we query instead of re-sending`() = runBlocking {
        val inner = com.example.cafepos.core.payment.LocalCardTerminal()
        val flaky = object : com.example.cafepos.core.payment.CardTerminal by inner {
            override fun charge(amountPoisha: Long, ref: String, callback: LegacyCardTerminal.Callback) {
                inner.charge(amountPoisha, ref, callback) // reached the terminal...
                throw RuntimeException("binder died")    // ...but the reply was lost
            }
        }
        val r = CardPaymentGateway(flaky).charge(60_000, "ref-flaky")
        assertEquals(CardResult.Approved(null), r)
        assertEquals(1, inner.attempts("ref-flaky"))
    }

    @Test fun `unreachable terminal on query is Unknown`() = runBlocking {
        val dead = object : com.example.cafepos.core.payment.CardTerminal {
            override fun charge(amountPoisha: Long, ref: String, callback: LegacyCardTerminal.Callback) = throw RuntimeException("down")
            override fun queryStatus(ref: String): String = throw RuntimeException("down")
            override fun attempts(ref: String): Int = throw RuntimeException("down")
        }
        assertTrue(CardPaymentGateway(dead).charge(60_000, "x") is CardResult.Unknown)
    }
}
