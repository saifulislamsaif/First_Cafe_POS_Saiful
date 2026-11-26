package com.example.cafepos.core.time

/** The device's clocks. [wallTime] can be changed by the cashier; [elapsedRealtime] cannot and only resets on reboot. */
interface DeviceClock {
    fun wallTime(): Long
    fun elapsedRealtime(): Long
    /** Changes on every reboot (Android: Settings.Global.BOOT_COUNT). */
    fun bootId(): String
}

/** JVM-only clock for tests and tools; a fresh boot per process. */
class SystemDeviceClock : DeviceClock {
    private val boot = java.util.UUID.randomUUID().toString()
    override fun wallTime(): Long = System.currentTimeMillis()
    override fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000
    override fun bootId(): String = boot
}
