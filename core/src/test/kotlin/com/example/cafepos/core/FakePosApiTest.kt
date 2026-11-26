package com.example.cafepos.core

import com.example.cafepos.core.api.FakeCatalogData
import com.example.cafepos.core.api.FakePosApi
import com.example.cafepos.core.api.FakeServerClock
import com.example.cafepos.core.api.FileFakeServerStore
import com.example.cafepos.core.api.ForcedFailure
import com.example.cafepos.core.api.HttpException
import com.example.cafepos.core.api.InMemoryFakeServerStore
import com.example.cafepos.core.api.OrderDto
import com.example.cafepos.core.api.OrderTotalsDto
import com.example.cafepos.core.time.InMemoryTimeAnchorStore
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import kotlin.random.Random

class FakePosApiTest {
    private val device = FakeDeviceClock(wall = Fixtures.dhaka("2026-11-20T10:00"))
    private val clock = FakeServerClock(device, InMemoryTimeAnchorStore())

    private fun api(store: com.example.cafepos.core.api.FakeServerStore = InMemoryFakeServerStore(), random: Boolean = false) =
        FakePosApi(store, clock, Random(42), randomFailures = random)

    private fun order(id: String) = OrderDto(
        clientOrderId = id, receiptNo = "T1-20261120-0001", terminalId = "T1", businessDay = "2026-11-20",
        createdAtServer = 0, catalogVersion = 1, lines = emptyList(),
        totals = OrderTotalsDto(0, emptyList(), 0, null, 0, 0, 0, 0), payments = emptyList(),
    )

    @Test fun `catalog carries version and server time 150 s ahead`() = runTest {
        val r = api().getCatalog()
        assertEquals(1, r.version)
        assertEquals(device.wall + 150_000, r.serverTime)
    }

    @Test fun `bump catalog to version 2 - Latte base 240`() = runTest {
        val api = api()
        api.setCatalogVersion(2)
        val latte = api.getCatalog().catalog.product("latte")!!
        assertEquals(24_000L, latte.basePrice)
    }

    @Test fun `postOrder is idempotent on client id`() = runTest {
        val api = api()
        val a = api.postOrder(order("c-1"))
        val b = api.postOrder(order("c-1"))
        assertFalse(a.duplicate)
        assertTrue(b.duplicate)
        assertEquals(a.serverOrderNo, b.serverOrderNo)
        assertEquals(1, api.storedOrders().size)
    }

    @Test fun `HTTP 500 after save - retry is a duplicate`() = runTest {
        val api = api()
        api.forceFailures(1, ForcedFailure.HTTP_500_AFTER_SAVE)
        try { api.postOrder(order("c-2")); fail() } catch (e: HttpException) { assertEquals(500, e.code) }
        assertEquals(1, api.storedOrders().size)
        assertTrue(api.postOrder(order("c-2")).duplicate)
        assertEquals(1, api.storedOrders().size)
    }

    @Test fun `server state survives a restart when file backed (TC-15 precondition)`() = runTest {
        val file = File.createTempFile("fake-server", ".json").apply { delete(); deleteOnExit() }
        val first = api(FileFakeServerStore(file))
        first.forceFailures(1, ForcedFailure.RESPONSE_LOST_AFTER_SAVE)
        try { first.postOrder(order("c-3")); fail() } catch (_: IOException) {}
        val afterRestart = api(FileFakeServerStore(file))
        val r = afterRestart.postOrder(order("c-3"))
        assertTrue(r.duplicate)
        assertEquals(1, afterRestart.storedOrders().size)
    }

    @Test fun `offline throws IOException without saving`() = runTest {
        val api = api()
        api.simulateOffline = true
        try { api.postOrder(order("c-4")); fail() } catch (_: IOException) {}
        assertEquals(0, api.storedOrders().size)
    }

    @Test fun `random failure rates are about 20 percent IO and 10 percent 500`() = runTest {
        val api = FakePosApi(InMemoryFakeServerStore(), clock, Random(7), latencyMillis = 0L..0L, randomFailures = true)
        var io = 0; var http = 0; val n = 5_000
        repeat(n) { i ->
            try { api.postOrder(order("r-$i")) } catch (e: HttpException) { http++ } catch (e: IOException) { io++ }
        }
        assertTrue("io=$io", io in 900..1100)
        assertTrue("http=$http", http in 400..600)
    }

    @Test fun `catalog data has the seven Appendix A products`() {
        assertEquals(7, FakeCatalogData.v1.products.size)
    }
}
