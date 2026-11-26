package com.example.first_cafe_pos_saiful.ui.orders

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.first_cafe_pos_saiful.data.db.OrderEntity
import com.example.first_cafe_pos_saiful.data.repo.CatalogRepository
import com.example.first_cafe_pos_saiful.data.repo.OrderDetail
import com.example.first_cafe_pos_saiful.data.repo.OrderRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OrdersViewModel @Inject constructor(
    private val orders: OrderRepository,
    catalogs: CatalogRepository,
) : ViewModel() {
    val orderList: StateFlow<List<OrderEntity>> = orders.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val timeZone: StateFlow<String?> = catalogs.catalog.map { it?.timeZone }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _detail = MutableStateFlow<OrderDetail?>(null)
    val detail: StateFlow<OrderDetail?> = _detail

    fun retry(localId: Long) = viewModelScope.launch { orders.retry(localId) }

    fun open(localId: Long) = viewModelScope.launch { _detail.value = orders.detail(localId) }
    fun close() { _detail.value = null }
}
