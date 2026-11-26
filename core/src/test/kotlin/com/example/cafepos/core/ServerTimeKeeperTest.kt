package com.example.cafepos.core

import com.example.cafepos.core.Fixtures.dhaka
import com.example.cafepos.core.api.FakeServerClock
import com.example.cafepos.core.pricing.priceOrder
import com.example.cafepos.core.time.BusinessDay
import com.example.cafepos.core.time.DeviceClock
import com.example.cafepos.core.time.InMemoryTimeAnchorStore
import com.example.cafepos.core.time.ServerTimeKeeper
import com.example.cafepos.core.time.TimeSource
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class FakeDeviceClock(var wall: Long, var elapsed: Long = 1_000_000, var boot: String = "boot-1") : DeviceClock {
    override fun wallTime() = wall
    override fun elapsedRealtime() = elapsed
    override fun bootId() = boot
    fun advance(ms: Long) { wall += ms; elapsed += ms }
}

class ServerTimeKeeperTest {
    private val serverAt1530 = dhaka("2026-11-20T15:30")

    @Test fun `TC-09 and C4 - phone clock says 19 Nov 09_00, the sale is still 20 Nov and priced as TC-06`() {
        val device = FakeDeviceClock(wall = dhaka("2026-11-20T15:27:30"))
        val store = InMemoryTimeAnchorStore()
        val keeper = ServerTimeKeeper(device, store)
        keeper.onServerTime(serverAt1530, requestStartElapsed = device.elapsed, responseElapsed = device.elapsed)

        device.wall = dhaka("2026-11-19T09:00") // cashier changes the clock, app is offline
        device.elapsed += 60_000                   // one real minute passes

        val now = keeper.now()
        assertEquals(TimeSource.SERVER, now.source)
        assertEquals(serverAt1530 + 60_000, now.epochMillis)
        assertEquals(LocalDate.of(2026, 11, 20), BusinessDay.of(now.epochMillis, "Asia/Dhaka"))
        assertEquals(109_400L, priceOrder(Fixtures.tc06Lines, Fixtures.catalog, "DEVS10", now.epochMillis).payable)
    }

    @Test fun `anchor survives an app restart in the same boot`() {
        val device = FakeDeviceClock(wall = 0)
        val store = InMemoryTimeAnchorStore()
        ServerTimeKeeper(device, store).onServerTime(serverAt1530, device.elapsed, device.elapsed)
        device.elapsed += 5_000
        device.wall = dhaka("2020-01-01T00:00")
        val restarted = ServerTimeKeeper(device, store) // new process, same store
        assertEquals(serverAt1530 + 5_000, restarted.nowMillis())
    }

    @Test fun `round trip is halved`() {
        val device = FakeDeviceClock(wall = 0, elapsed = 10_000)
        val keeper = ServerTimeKeeper(device, InMemoryTimeAnchorStore())
        keeper.onServerTime(serverAt1530, requestStartElapsed = 10_000, responseElapsed = 12_000)
        device.elapsed = 12_000
        assertEquals(serverAt1530 + 1_000, keeper.nowMillis())
    }

    @Test fun `after reboot it estimates from the last offset and never goes backwards`() {
        val device = FakeDeviceClock(wall = serverAt1530 - 150_000)
        val store = InMemoryTimeAnchorStore()
        ServerTimeKeeper(device, store).onServerTime(serverAt1530, device.elapsed, device.elapsed)
        // reboot: new boot id, elapsed restarts, wall moved forward 10 minutes
        device.boot = "boot-2"; device.elapsed = 5_000; device.wall += 600_000
        val est = ServerTimeKeeper(device, store).now()
        assertEquals(TimeSource.ESTIMATED, est.source)
        assertEquals(serverAt1530 + 600_000, est.epochMillis)
        // cashier sets the clock back a day after the reboot: never earlier than the last server reading
        device.wall -= 86_400_000
        assertEquals(serverAt1530, ServerTimeKeeper(device, store).nowMillis())
    }

    @Test fun `fake server clock is 150 s ahead and ignores phone clock changes`() {
        val device = FakeDeviceClock(wall = 1_000_000_000_000)
        val store = InMemoryTimeAnchorStore()
        val clock = FakeServerClock(device, store)
        assertEquals(1_000_000_150_000, clock.now())
        device.wall -= 86_400_000 // phone set back a day
        device.elapsed += 1_000
        assertEquals(1_000_000_151_000, clock.now())
        assertEquals(1_000_000_151_000, FakeServerClock(device, store).now()) // survives a restart
    }
}
