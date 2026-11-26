package com.example.first_cafe_pos_saiful.payment

import com.example.cafepos.core.catalog.PosJson
import com.example.cafepos.core.money.Money
import com.example.cafepos.core.payment.CardPaymentGateway
import com.example.cafepos.core.payment.CardResult
import com.example.cafepos.core.pricing.CartLine
import com.example.cafepos.core.pricing.InvalidOrderException
import com.example.cafepos.core.pricing.PriceBreakdown
import com.example.cafepos.core.pricing.priceOrder
import com.example.cafepos.core.time.BusinessDay
import com.example.cafepos.core.time.ServerTimeKeeper
import com.example.first_cafe_pos_saiful.data.db.CardAttemptEntity
import com.example.first_cafe_pos_saiful.data.db.CardAttemptStatus
import com.example.first_cafe_pos_saiful.data.db.CheckoutDao
import com.example.first_cafe_pos_saiful.data.db.CheckoutSessionEntity
import com.example.first_cafe_pos_saiful.data.db.PaymentMethod
import com.example.first_cafe_pos_saiful.data.db.ResolvedBy
import com.example.first_cafe_pos_saiful.data.db.SessionStatus
import com.example.first_cafe_pos_saiful.data.repo.CatalogRepository
import com.example.first_cafe_pos_saiful.data.repo.CheckoutRepository
import com.example.first_cafe_pos_saiful.data.repo.NewPayment
import com.example.first_cafe_pos_saiful.di.ApplicationScope
import com.example.first_cafe_pos_saiful.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import java.util.Collections
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

sealed interface PayResult {
    data class Ok(val change: Long? = null) : PayResult
    data class Rejected(val reason: String) : PayResult
}

sealed interface OpenCheckoutResult {
    data class Opened(val clientId: String) : OpenCheckoutResult
    /** Only one sale can be in payment at a time; resume it. */
    data class AlreadyOpen(val clientId: String) : OpenCheckoutResult
    data class Error(val message: String) : OpenCheckoutResult
}

/**
 * Owns every payment state change. All transitions run under one [mutex] and re-read Room first, so double taps,
 * duplicate callbacks and recovery can never produce a second charge, payment or order.
 *
 * Card charges run in the [ApplicationScope], so rotation/leaving the screen does not cancel them. The ref is in
 * Room (PENDING) before charge() is called; after process death [recover] resolves it with queryStatus only.
 */
@Singleton
class PaymentCoordinator @Inject constructor(
    private val checkout: CheckoutRepository,
    private val dao: CheckoutDao,
    private val catalogs: CatalogRepository,
    private val gateway: CardPaymentGateway,
    private val timeKeeper: ServerTimeKeeper,
    private val scheduler: SyncScheduler,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val mutex = Mutex()
    /** Refs with a charge() in flight in THIS process. */
    private val inFlight: MutableSet<String> = Collections.synchronizedSet(mutableSetOf())

    /** D3: the clientId is created and stored here, with the frozen breakdown, before any tender. */
    suspend fun openCheckout(cart: List<CartLine>, coupon: String?): OpenCheckoutResult = mutex.withLock {
        dao.openSession()?.let { return OpenCheckoutResult.AlreadyOpen(it.clientId) }
        if (cart.isEmpty()) return OpenCheckoutResult.Error("Cart is empty")
        val catalog = catalogs.current() ?: return OpenCheckoutResult.Error("Catalog not loaded yet")
        val now = timeKeeper.now()
        val breakdown = try {
            priceOrder(cart, catalog, coupon, now.epochMillis)
        } catch (e: InvalidOrderException) {
            return OpenCheckoutResult.Error(e.violations.joinToString("\n") { it.message })
        }
        val clientId = UUID.randomUUID().toString()
        dao.insertSession(
            CheckoutSessionEntity(
                clientId = clientId,
                status = SessionStatus.OPEN,
                createdAtServer = now.epochMillis,
                businessDay = BusinessDay.key(now.epochMillis, catalog.timeZone),
                timeSource = now.source,
                catalogVersion = catalog.version,
                couponCode = breakdown.couponCode,
                cartJson = PosJson.encodeToString(ListSerializer(CartLine.serializer()), cart),
                breakdownJson = PosJson.encodeToString(PriceBreakdown.serializer(), breakdown),
                payable = breakdown.payable,
            ),
        )
        OpenCheckoutResult.Opened(clientId)
    }

    /**
     * Starts a card charge and returns at once; the UI observes the attempt row.
     * Returns the launched job (tests can join it).
     */
    suspend fun chargeCard(clientId: String, amount: Long): Pair<PayResult, Job?> {
        val ref = mutex.withLock {
            val session = dao.session(clientId) ?: return PayResult.Rejected("Unknown sale") to null
            if (session.status != SessionStatus.OPEN) return PayResult.Rejected("Sale is ${session.status}") to null
            val attempts = dao.attempts(clientId)
            blockingAttemptReason(attempts)?.let { return PayResult.Rejected(it) to null }
            val remaining = session.payable - attempts.approvedTotal()
            if (amount <= 0) return PayResult.Rejected("Enter a card amount") to null
            if (amount > remaining) return PayResult.Rejected("Card amount exceeds remaining ${Money.format(remaining)}") to null
            val ref = "$clientId-C${attempts.size + 1}"
            // Committed BEFORE the terminal is touched (D3).
            dao.insertAttempt(
                CardAttemptEntity(ref = ref, sessionClientId = clientId, amount = amount, status = CardAttemptStatus.PENDING, createdAtServer = timeKeeper.nowMillis()),
            )
            inFlight += ref
            ref
        }
        val job = scope.launch {
            try {
                val result = gateway.charge(amount, ref) // the ONLY charge() call in the app
                onCardResult(ref, result, ResolvedBy.TERMINAL)
            } finally {
                inFlight -= ref
            }
        }
        return PayResult.Ok() to job
    }

    /** Cash is always the closing tender and must cover the whole remaining amount (D4). */
    suspend fun payCash(clientId: String, tendered: Long): PayResult = mutex.withLock {
        val session = dao.session(clientId) ?: return PayResult.Rejected("Unknown sale")
        if (session.status != SessionStatus.OPEN) return PayResult.Rejected("Sale is ${session.status}")
        val attempts = dao.attempts(clientId)
        blockingAttemptReason(attempts)?.let { return PayResult.Rejected(it) }
        val remaining = session.payable - attempts.approvedTotal()
        if (remaining <= 0) return PayResult.Rejected("Nothing left to pay")
        if (tendered < remaining) return PayResult.Rejected("Tendered ${Money.format(tendered)} does not cover ${Money.format(remaining)}")
        val change = tendered - remaining
        checkout.completeSession(
            clientId,
            approvedCards = attempts.filter { it.status == CardAttemptStatus.APPROVED },
            cash = NewPayment(PaymentMethod.CASH, remaining, tendered = tendered, change = change),
            completedAtServer = timeKeeper.nowMillis(),
        )
        scheduler.enqueue()
        PayResult.Ok(change)
    }

    /** UNKNOWN attempt: ask the terminal again (never charges). */
    suspend fun recheckCard(ref: String) {
        onCardResult(ref, gateway.queryStatus(ref), ResolvedBy.CASHIER)
    }

    /**
     * UNKNOWN attempt the cashier says was not charged. We query first: if the terminal says APPROVED/DECLINED that wins.
     * Only a NOT_FOUND result lets it be voided, so a real charge can never be thrown away.
     */
    suspend fun markNotCharged(ref: String): PayResult {
        val status = gateway.queryStatus(ref)
        if (status !is CardResult.Unknown) {
            onCardResult(ref, status, ResolvedBy.CASHIER)
            return PayResult.Rejected(if (status is CardResult.Approved) "Terminal says APPROVED - recorded as paid" else "Terminal says DECLINED")
        }
        return mutex.withLock {
            val changed = dao.resolveAttempt(ref, CardAttemptStatus.UNKNOWN, CardAttemptStatus.VOIDED, null, "Marked not charged (terminal: ${status.reason})", ResolvedBy.CASHIER, timeKeeper.nowMillis())
            if (changed == 1) PayResult.Ok() else PayResult.Rejected("Attempt is no longer unknown")
        }
    }

    suspend fun cancelSale(clientId: String): PayResult = mutex.withLock {
        val session = dao.session(clientId) ?: return PayResult.Rejected("Unknown sale")
        if (session.status != SessionStatus.OPEN) return PayResult.Rejected("Sale is ${session.status}")
        val attempts = dao.attempts(clientId)
        if (attempts.any { it.status in setOf(CardAttemptStatus.APPROVED, CardAttemptStatus.PENDING, CardAttemptStatus.UNKNOWN) }) {
            return PayResult.Rejected("A card payment is approved or unresolved; the sale cannot be cancelled")
        }
        dao.closeSession(clientId, SessionStatus.CANCELLED, null)
        PayResult.Ok()
    }

    /**
     * On process start: every PENDING attempt not in flight here was interrupted (process death). Resolve it with
     * queryStatus - never charge() - then complete any session that is now fully covered.
     */
    suspend fun recover() {
        dao.pendingAttempts().filter { it.ref !in inFlight }.forEach { attempt ->
            onCardResult(attempt.ref, gateway.queryStatus(attempt.ref), ResolvedBy.RECOVERY)
        }
        dao.openSession()?.let { mutex.withLock { completeIfCovered(it.clientId) } }
    }

    private suspend fun onCardResult(ref: String, result: CardResult, by: ResolvedBy) = mutex.withLock {
        val attempt = dao.attempt(ref) ?: return@withLock
        val now = timeKeeper.nowMillis()
        val from = attempt.status
        if (from != CardAttemptStatus.PENDING && from != CardAttemptStatus.UNKNOWN) return@withLock // already final
        when (result) {
            is CardResult.Approved -> dao.resolveAttempt(ref, from, CardAttemptStatus.APPROVED, result.authCode, null, by, now)
            is CardResult.Declined -> dao.resolveAttempt(ref, from, CardAttemptStatus.DECLINED, null, result.reason, by, now)
            is CardResult.Unknown -> if (from == CardAttemptStatus.PENDING) {
                dao.resolveAttempt(ref, from, CardAttemptStatus.UNKNOWN, null, result.reason, by, now)
            }
        }
        completeIfCovered(attempt.sessionClientId)
    }

    /** Must be called under [mutex]. Completes a card-only (or card-covered) sale. */
    private suspend fun completeIfCovered(clientId: String) {
        val session = dao.session(clientId) ?: return
        if (session.status != SessionStatus.OPEN) return
        val attempts = dao.attempts(clientId)
        if (blockingAttemptReason(attempts) != null) return
        if (attempts.approvedTotal() == session.payable) {
            checkout.completeSession(clientId, attempts.filter { it.status == CardAttemptStatus.APPROVED }, cash = null, completedAtServer = timeKeeper.nowMillis())
            scheduler.enqueue()
        }
    }

    private fun blockingAttemptReason(attempts: List<CardAttemptEntity>): String? = when {
        attempts.any { it.status == CardAttemptStatus.PENDING } -> "A card payment is in progress"
        attempts.any { it.status == CardAttemptStatus.UNKNOWN } -> "Resolve the unknown card result first"
        else -> null
    }

    private fun List<CardAttemptEntity>.approvedTotal() = filter { it.status == CardAttemptStatus.APPROVED }.sumOf { it.amount }
}
