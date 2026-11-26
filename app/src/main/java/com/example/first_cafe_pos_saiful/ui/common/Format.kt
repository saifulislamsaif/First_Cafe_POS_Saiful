package com.example.first_cafe_pos_saiful.ui.common

import com.example.cafepos.core.money.Money
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val TIME = DateTimeFormatter.ofPattern("HH:mm:ss")

fun money(poisha: Long): String = Money.format(poisha)

fun zoneOrDefault(zoneId: String?): ZoneId = zoneId?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: ZoneId.systemDefault()

fun formatDateTime(epochMillis: Long, zoneId: String?): String = DATE_TIME.format(Instant.ofEpochMilli(epochMillis).atZone(zoneOrDefault(zoneId)))

fun formatTime(epochMillis: Long, zoneId: String?): String = TIME.format(Instant.ofEpochMilli(epochMillis).atZone(zoneOrDefault(zoneId)))
