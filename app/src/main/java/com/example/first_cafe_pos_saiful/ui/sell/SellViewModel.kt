package com.example.first_cafe_pos_saiful.ui.sell

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cafepos.core.catalog.Catalog
import com.example.cafepos.core.catalog.PosJson
import com.example.cafepos.core.catalog.Selection
import com.example.cafepos.core.pricing.CartLine
import com.example.cafepos.core.pricing.InvalidOrderException
import com.example.cafepos.core.pricing.PriceBreakdown
import com.example.cafepos.core.pricing.priceOrder
import com.example.cafepos.core.time.ServerNow
import com.example.cafepos.core.time.ServerTimeKeeper
import com.example.first_cafe_pos_saiful.data.db.CheckoutSessionEntity
import com.example.first_cafe_pos_saiful.data.repo.CatalogRepository
import com.example.first_cafe_pos_saiful.data.repo.CatalogSyncState
import com.example.first_cafe_pos_saiful.payment.OpenCheckoutResult
import com.example.first_cafe_pos_saiful.payment.PaymentCoordinator
import com.example.first_cafe_pos_saiful.ui.common.ticker
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject

sealed interface CartPreview {
    data object Empty : CartPreview
    data class Priced(val breakdown: PriceBreakdown) : CartPreview
    data class Invalid(val messages: List<String>) : CartPreview
}

data class SellUiState(
    val catalog: Catalog? = null,
    val catalogState: CatalogSyncState = CatalogSyncState.Idle,
    val cart: List<CartLine> = emptyList(),
    val coupon: String = "",
    val preview: CartPreview = CartPreview.Empty,
    val now: ServerNow? = null,
    val openSession: CheckoutSessionEntity? = null,
    val busy: Boolean = false,
)

sealed interface SellEvent {
    data class GoToPayment(val clientId: String) : SellEvent
    data class Message(val text: String) : SellEvent
}

@HiltViewModel
class SellViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val catalogs: CatalogRepository,
    private val coordinator: PaymentCoordinator,
    private val checkoutRepo: com.example.first_cafe_pos_saiful.data.repo.CheckoutRepository,
    timeKeeper: ServerTimeKeeper,
) : ViewModel() {

    // Cart survives rotation (ViewModel) and process death (SavedStateHandle).
    private val cart = MutableStateFlow(restoreCart())
    private val coupon = MutableStateFlow(savedState.get<String>(KEY_COUPON) ?: "")
    private val busy = MutableStateFlow(false)
    private val events = Channel<SellEvent>(Channel.BUFFERED)
    val eventFlow = events.receiveAsFlow()

    // Re-price every second (so the happy-hour edge shows live) and on every cart change.
    private val secondTick = timeKeeper.ticker().distinctUntilChanged { a, b -> a.epochMillis / 1_000 == b.epochMillis / 1_000 }

    val state: StateFlow<SellUiState> = combine(
        combine(catalogs.catalog, catalogs.syncState, ::Pair),
        combine(cart, coupon, ::Pair),
        secondTick,
        checkoutRepo.observeOpenSession(),
        busy,
    ) { (catalog, catalogState), (lines, code), now, open, isBusy ->
        SellUiState(
            catalog = catalog,
            catalogState = catalogState,
            cart = lines,
            coupon = code,
            preview = preview(lines, catalog, code, now.epochMillis),
            now = now,
            openSession = open,
            busy = isBusy,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SellUiState())

    fun add(selection: Selection, quantity: Int) = updateCart { it + CartLine(selection, quantity) }
    fun remove(index: Int) = updateCart { it.filterIndexed { i, _ -> i != index } }
    fun changeQuantity(index: Int, delta: Int) = updateCart { lines ->
        lines.mapIndexed { i, l -> if (i == index) l.copy(quantity = (l.quantity + delta).coerceAtLeast(1)) else l }
    }
    fun clearCart() = updateCart { emptyList() }

    fun setCoupon(text: String) {
        coupon.value = text
        savedState[KEY_COUPON] = text
    }

    fun checkout() {
        if (busy.value) return
        busy.value = true
        viewModelScope.launch {
            try {
                when (val r = coordinator.openCheckout(cart.value, coupon.value)) {
                    is OpenCheckoutResult.Opened -> {
                        clearCart(); setCoupon("")
                        events.send(SellEvent.GoToPayment(r.clientId))
                    }
                    is OpenCheckoutResult.AlreadyOpen -> {
                        events.send(SellEvent.Message("Finish the sale already in payment first"))
                        events.send(SellEvent.GoToPayment(r.clientId))
                    }
                    is OpenCheckoutResult.Error -> events.send(SellEvent.Message(r.message))
                }
            } finally {
                busy.value = false
            }
        }
    }

    fun retryCatalog() {
        viewModelScope.launch { runCatching { catalogs.refresh() }.onFailure { events.send(SellEvent.Message("Catalog: ${it.message}")) } }
    }

    private fun updateCart(transform: (List<CartLine>) -> List<CartLine>) {
        cart.value = transform(cart.value)
        savedState[KEY_CART] = PosJson.encodeToString(ListSerializer(CartLine.serializer()), cart.value)
    }

    private fun restoreCart(): List<CartLine> = savedState.get<String>(KEY_CART)
        ?.let { runCatching { PosJson.decodeFromString(ListSerializer(CartLine.serializer()), it) }.getOrNull() }
        ?: emptyList()

    private fun preview(lines: List<CartLine>, catalog: Catalog?, code: String, now: Long): CartPreview {
        if (lines.isEmpty() || catalog == null) return CartPreview.Empty
        return try {
            CartPreview.Priced(priceOrder(lines, catalog, code, now))
        } catch (e: InvalidOrderException) {
            CartPreview.Invalid(e.violations.map { it.message })
        }
    }

    private companion object {
        const val KEY_CART = "cart"
        const val KEY_COUPON = "coupon"
    }
}
