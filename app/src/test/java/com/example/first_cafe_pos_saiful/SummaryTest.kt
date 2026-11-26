package com.example.first_cafe_pos_saiful

import com.example.cafepos.core.api.FakeCatalogData
import com.example.cafepos.core.summary.priceSeeds
import com.example.cafepos.core.summary.summarize
import com.example.cafepos.core.summary.toSummaryOrder
import com.example.first_cafe_pos_saiful.payment.OpenCheckoutResult
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SummaryTest {
    private val env = TestEnv()

    @After fun tearDown() = env.close()

    @Test fun `TC-18 summary for 20 Nov with Appendix B matches ANSWERS Q1-Q3`() = runBlocking {
        env.seeder.seedIfNeeded()
        env.seeder.seedIfNeeded() // idempotent
        val s = env.summaries.observe("2026-11-20").first()

        assertEquals(491_400L, s.totalPayable)   // Q1: 4,914.00
        assertEquals(6, s.orderCount)
        assertEquals(232_500L, s.cashTotal)      // Q2: 2,325.00
        assertEquals(258_900L, s.cardTotal)      //     2,589.00
        assertEquals("Croissant", s.topItem!!.productName) // Q3
        assertEquals(9, s.topItem!!.units)
        assertEquals(0, s.unsyncedCount)

        // Room SQL and the pure core aggregation agree.
        assertEquals(summarize(priceSeeds(FakeCatalogData.v1).map { it.toSummaryOrder() }), s)
        assertEquals(listOf(34_700L, 87_600L, 98_800L, 121_300L, 52_000L, 97_000L),
            env.db.orderDao().observeDay("2026-11-20").first().sortedBy { it.clientId }.map { it.payable })
    }

    @Test fun `summary Flow updates the moment a sale is saved`() = runBlocking {
        env.seeder.seedIfNeeded()
        env.loadCatalog() // server time 20 Nov 15:30
        val flow = env.summaries.observe("2026-11-20")
        assertEquals(6, flow.first().orderCount)

        val id = (env.coordinator.openCheckout(TestEnv.tc06, "DEVS10") as OpenCheckoutResult.Opened).clientId
        env.coordinator.chargeCard(id, 60_000).second!!.join()
        env.coordinator.payCash(id, 50_000)

        val s = flow.first()
        assertEquals(7, s.orderCount)
        assertEquals(491_400L + 109_400L, s.totalPayable)
        assertEquals(258_900L + 60_000L, s.cardTotal)
        assertEquals(232_500L + 49_400L, s.cashTotal) // applied cash, not tendered
        assertEquals(1, s.unsyncedCount)
        assertEquals(11, s.topItem!!.units) // croissant 9 + 2
    }

    @Test fun `other days are separate`() = runBlocking {
        env.seeder.seedIfNeeded()
        assertEquals(0, env.summaries.observe("2026-11-21").first().orderCount)
    }
}
