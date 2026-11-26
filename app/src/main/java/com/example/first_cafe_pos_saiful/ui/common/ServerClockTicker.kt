package com.example.first_cafe_pos_saiful.ui.common

import com.example.cafepos.core.time.ServerNow
import com.example.cafepos.core.time.ServerTimeKeeper
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** Emits the current server time every second (for display and live re-pricing at boundaries). */
fun ServerTimeKeeper.ticker(periodMillis: Long = 1_000): Flow<ServerNow> = flow {
    while (true) {
        emit(now())
        delay(periodMillis)
    }
}
