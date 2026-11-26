package com.example.first_cafe_pos_saiful.ui.payment

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.cafepos.core.money.Money
import com.example.cafepos.core.payment.CardPaymentGateway
import com.example.cafepos.core.pricing.PriceBreakdown
import com.example.first_cafe_pos_saiful.data.db.CardAttemptEntity
import com.example.first_cafe_pos_saiful.data.db.CardAttemptStatus
import com.example.first_cafe_pos_saiful.data.db.CheckoutSessionEntity
import com.example.first_cafe_pos_saiful.data.db.OrderEntity
import com.example.first_cafe_pos_saiful.data.db.PaymentEntity
import com.example.first_cafe_pos_saiful.data.repo.CheckoutRepository
import com.example.first_cafe_pos_saiful.data.repo.OrderRepository
import com.example.first_cafe_pos_saiful.payment.PayResult
import com.example.first_cafe_pos_saiful.payment.PaymentCoordinator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class PaymentUiState(
    val loading: Boolean = true,
    val session: CheckoutSessionEntity? = null,
    val breakdown: PriceBreakdown? = null,
    val attempts: List<CardAttemptEntity> = emptyList(),
    val order: OrderEntity? = null,
    val payments: List<PaymentEntity> = emptyList(),
    /** ref -> how many times charge() reached the terminal (proof of "never charged twice"). */
    val terminalCharges: Map<String, Int?> = emptyMap(),
) {
    val payable: Long get() = session?.payable ?: 0
    val approved: Long get() = attempts.filter { it.status == CardAttemptStatus.APPROVED }.sumOf { it.amount }
    val remaining: Long get() = payable - approved
    val pending: CardAttemptEntity? get() = attempts.firstOrNull { it.status == CardAttemptStatus.PENDING }
    val unknown: CardAttemptEntity? get() = attempts.firstOrNull { it.status == CardAttemptStatus.UNKNOWN }
    val locked: Boolean get() = pending != null || unknown != null
    val change: Long? get() = payments.firstOrNull { it.change != null }?.change
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class PaymentViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val coordinator: PaymentCoordinator,
    private val checkout: CheckoutRepository,
    private val gateway: CardPaymentGateway,
    private val orders: OrderRepository,
) : ViewModel() {
    /** Navigation argument; restored by SavedStateHandle after rotation and process death. */
    val clientId: String = checkNotNull(savedState["clientId"])

    private val messages = Channel<String>(Channel.BUFFERED)
    val messageFlow = messages.receiveAsFlow()

    private val sessionFlow = checkout.observeSession(clientId)
    private val attemptsFlow = checkout.observeAttempts(clientId)
    private val terminalCharges = attemptsFlow.mapLatest { list -> list.associate { it.ref to gateway.terminalAttempts(it.ref) } }

    val state: StateFlow<PaymentUiState> = combine(
        combine(attemptsFlow, terminalCharges, ::Pair),
        sessionFlow,
        sessionFlow.flatMapLatest { s -> s?.orderLocalId?.let { orders.observeOrder(it) } ?: flowOf(null) },
        sessionFlow.flatMapLatest { s -> s?.orderLocalId?.let { orders.observePayments(it) } ?: flowOf(emptyList()) },
    ) { (attempts, charges), session, order, payments ->
        PaymentUiState(
            loading = false,
            session = session,
            breakdown = session?.let { checkout.decodeBreakdown(it) },
            attempts = attempts,
            order = order,
            payments = payments,
            terminalCharges = charges,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PaymentUiState())

    fun chargeCard(amountText: String) = launchAction {
        val amount = Money.parse(amountText) ?: return@launchAction PayResult.Rejected("Invalid card amount")
        coordinator.chargeCard(clientId, amount).first
    }

    fun payCash(tenderedText: String) = launchAction {
        val tendered = Money.parse(tenderedText) ?: return@launchAction PayResult.Rejected("Invalid cash amount")
        coordinator.payCash(clientId, tendered)
    }

    fun recheck(ref: String) = launchAction { coordinator.recheckCard(ref); PayResult.Ok() }
    fun markNotCharged(ref: String) = launchAction { coordinator.markNotCharged(ref) }
    fun cancel() = launchAction { coordinator.cancelSale(clientId) }

    private fun launchAction(block: suspend () -> PayResult) {
        viewModelScope.launch {
            when (val r = block()) {
                is PayResult.Rejected -> messages.send(r.reason)
                is PayResult.Ok -> Unit
            }
        }
    }
}
