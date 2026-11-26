package com.example.cafepos.core.time

import kotlinx.serialization.Serializable

/**
 * A server time reading pinned to the device's monotonic clock.
 * [wallAtSync] is the (possibly wrong) device wall clock at that moment; only used after a reboot.
 */
@Serializable
data class TimeAnchor(
    val serverTime: Long,
    val elapsedAtSync: Long,
    val bootId: String,
    val wallAtSync: Long,
)

interface TimeAnchorStore {
    fun load(): TimeAnchor?
    fun save(anchor: TimeAnchor)
}

class InMemoryTimeAnchorStore(private var anchor: TimeAnchor? = null) : TimeAnchorStore {
    override fun load(): TimeAnchor? = anchor
    override fun save(anchor: TimeAnchor) { this.anchor = anchor }
}

enum class TimeSource {
    /** Anchor from this boot: server time + monotonic elapsed. Immune to the device clock. */
    SERVER,
    /** Device rebooted since the last sync: wall clock + last known offset, never earlier than the last server reading. */
    ESTIMATED,
    /** Never synced. */
    DEVICE,
}

data class ServerNow(val epochMillis: Long, val source: TimeSource)

/**
 * D1: server time = last server reading + (elapsedRealtime now - elapsedRealtime at reading).
 * elapsedRealtime is monotonic and ignores wall-clock changes, so the cashier changing the phone's clock has no effect.
 * The anchor is persisted, so it survives process death; elapsedRealtime keeps counting across app restarts.
 */
class ServerTimeKeeper(
    private val device: DeviceClock,
    private val store: TimeAnchorStore,
) {
    @Volatile private var cached: TimeAnchor? = store.load()

    /**
     * Record a server time from a response. [requestStartElapsed]/[responseElapsed] bracket the call; the server
     * stamped its time somewhere in between, so we assume the middle (NTP-style) and anchor at the response.
     */
    @Synchronized
    fun onServerTime(serverTime: Long, requestStartElapsed: Long, responseElapsed: Long) {
        val halfRtt = ((responseElapsed - requestStartElapsed).coerceAtLeast(0)) / 2
        val anchor = TimeAnchor(
            serverTime = serverTime + halfRtt,
            elapsedAtSync = responseElapsed,
            bootId = device.bootId(),
            wallAtSync = device.wallTime(),
        )
        cached = anchor
        store.save(anchor)
    }

    fun now(): ServerNow {
        val anchor = cached ?: return ServerNow(device.wallTime(), TimeSource.DEVICE)
        return if (anchor.bootId == device.bootId()) {
            ServerNow(anchor.serverTime + (device.elapsedRealtime() - anchor.elapsedAtSync), TimeSource.SERVER)
        } else {
            val offset = anchor.serverTime - anchor.wallAtSync
            ServerNow(maxOf(device.wallTime() + offset, anchor.serverTime), TimeSource.ESTIMATED)
        }
    }

    fun nowMillis(): Long = now().epochMillis

    fun hasAnchor(): Boolean = cached != null
}
