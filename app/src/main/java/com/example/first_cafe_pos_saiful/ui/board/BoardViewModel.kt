package com.example.first_cafe_pos_saiful.ui.board

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cafepos.core.api.FakeOrderSocket
import com.example.first_cafe_pos_saiful.data.db.OrderEntity
import com.example.first_cafe_pos_saiful.data.db.SyncStatus
import com.example.first_cafe_pos_saiful.data.repo.OrderRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

enum class BoardColumn { PENDING, SYNCED, FAILED }

data class BoardCard(val order: OrderEntity, val column: BoardColumn, val viaSocket: Boolean)

/**
 * Bonus: live order board. Room gives the local truth; the fake WebSocket pushes "server accepted" the moment the
 * server stores an order, so a card jumps to SYNCED even before the worker has written the response to Room.
 */
@HiltViewModel
class BoardViewModel @Inject constructor(
    orders: OrderRepository,
    socket: FakeOrderSocket,
) : ViewModel() {
    private val acked = socket.connect()
        .runningFold(emptyMap<String, String>()) { acc, e -> acc + (e.clientOrderId to e.serverOrderNo) }
        .onStart { emit(emptyMap()) }

    val cards: StateFlow<List<BoardCard>> = combine(orders.observeAll(), acked) { list, ack ->
        list.take(50).map { o ->
            val socketSaysSynced = o.clientId in ack
            val column = when {
                o.syncStatus == SyncStatus.SYNCED || socketSaysSynced -> BoardColumn.SYNCED
                o.syncStatus == SyncStatus.FAILED -> BoardColumn.FAILED
                else -> BoardColumn.PENDING
            }
            BoardCard(o, column, viaSocket = socketSaysSynced && o.syncStatus != SyncStatus.SYNCED)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}
