package com.example.cafepos.core.api

import com.example.cafepos.core.time.DeviceClock
import com.example.cafepos.core.time.TimeAnchor
import com.example.cafepos.core.time.TimeAnchorStore

/**
 * The fake server's own clock: [aheadMillis] ahead of real time, driven by the monotonic clock so that changing the
 * phone's wall clock never moves it. Its anchor is persisted (like a real server's clock, it outlives our process).
 * Only on a device reboot does it re-read the wall clock - a limitation of running the "server" on the phone.
 */
class FakeServerClock(
    private val device: DeviceClock,
    private val store: TimeAnchorStore,
    private val aheadMillis: Long = DEFAULT_AHEAD_MILLIS,
) {
    @Synchronized
    fun now(): Long {
        var anchor = store.load()
        if (anchor == null || anchor.bootId != device.bootId()) {
            anchor = anchorAt(device.wallTime() + aheadMillis)
        }
        return anchor.serverTime + (device.elapsedRealtime() - anchor.elapsedAtSync)
    }

    /** Test hook: set the server's current time. */
    @Synchronized
    fun set(serverTime: Long) {
        anchorAt(serverTime)
    }

    private fun anchorAt(serverTime: Long): TimeAnchor {
        val a = TimeAnchor(serverTime, device.elapsedRealtime(), device.bootId(), device.wallTime())
        store.save(a)
        return a
    }

    companion object {
        const val DEFAULT_AHEAD_MILLIS = 150_000L
    }
}
