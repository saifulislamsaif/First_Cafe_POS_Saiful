package com.example.cafepos.core.time

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object BusinessDay {
    /** The business day (calendar date in [zoneId]) of a server timestamp. */
    fun of(serverTime: Long, zoneId: String): LocalDate = Instant.ofEpochMilli(serverTime).atZone(ZoneId.of(zoneId)).toLocalDate()

    /** "2026-11-20", the format stored in Room. */
    fun key(serverTime: Long, zoneId: String): String = of(serverTime, zoneId).toString()
}
