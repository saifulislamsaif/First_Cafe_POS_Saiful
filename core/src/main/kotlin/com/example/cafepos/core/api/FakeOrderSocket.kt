package com.example.cafepos.core.api

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
import kotlin.random.Random

/** A fake WebSocket: pushes server-side order events with a small delivery delay. */
class FakeOrderSocket(private val controls: FakeServerControls, private val random: Random = Random.Default) {
    fun connect(): Flow<ServerOrderEvent> = controls.events.onEach { delay(random.nextLong(50, 300)) }
}
