package com.example.first_cafe_pos_saiful.data.time

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.example.cafepos.core.time.DeviceClock

/** elapsedRealtime is monotonic and unaffected by the cashier changing the clock; BOOT_COUNT tells reboots apart. */
class AndroidDeviceClock(private val context: Context) : DeviceClock {
    override fun wallTime(): Long = System.currentTimeMillis()
    override fun elapsedRealtime(): Long = SystemClock.elapsedRealtime()
    override fun bootId(): String {
        val count = runCatching { Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT) }.getOrNull()
        // Fallback: approximate boot instant, rounded to a minute so small drifts don't look like a reboot.
        return count?.toString() ?: ("t" + (System.currentTimeMillis() - SystemClock.elapsedRealtime()) / 60_000)
    }
}
