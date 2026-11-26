package com.example.first_cafe_pos_saiful.data.repo

import androidx.room.withTransaction
import com.example.cafepos.core.catalog.PosJson
import com.example.cafepos.core.pricing.AppliedPromotion
import com.example.cafepos.core.pricing.PriceBreakdown
import com.example.cafepos.core.pricing.PricedModifier
import com.example.cafepos.core.receipt.ReceiptNumber
import com.example.cafepos.core.time.TimeSource
import com.example.first_cafe_pos_saiful.AppConfig
import com.example.first_cafe_pos_saiful.data.db.CardAttemptEntity
import com.example.first_cafe_pos_saiful.data.db.CheckoutDao
import com.example.first_cafe_pos_saiful.data.db.CheckoutSessionEntity
import com.example.first_cafe_pos_saiful.data.db.OrderDao
import com.example.first_cafe_pos_saiful.data.db.OrderEntity
import com.example.first_cafe_pos_saiful.data.db.OrderLineEntity
import com.example.first_cafe_pos_saiful.data.db.PaymentEntity
import com.example.first_cafe_pos_saiful.data.db.PaymentMethod
import com.example.first_cafe_pos_saiful.data.db.PosDatabase
import com.example.first_cafe_pos_saiful.data.db.SessionStatus
import com.example.first_cafe_pos_saiful.data.db.SyncStatus
import kotlinx.serialization.builtins.ListSerializer
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

/** A payment about to be written with its order (orderLocalId is filled in inside the transaction). */
data class NewPayment(
    val method: PaymentMethod,
    val amount: Long,
    val tendered: Long? = null,
    val change: Long? = null,
    val cardRef: String? = null,
    val authCode: String? = null,
)

/** Everything needed to write one paid order. */
data class PaidOrder(
    val clientId: String,
    val breakdown: PriceBreakdown,
    val businessDay: String,
    val createdAtServer: Long,
    val completedAtServer: Long,
    val timeSource: TimeSource,
    val payments: List<NewPayment>,
    val syncStatus: SyncStatus = SyncStatus.PENDING_SYNC,
    val serverOrderNo: String? = null,
)

/** Room writes for checkout sessions, card attempts and paid orders. */
@Singleton
class CheckoutRepository @Inject constructor(
    private val db: PosDatabase,
    private val checkoutDao: CheckoutDao,
    private val orderDao: OrderDao,
) {
    fun observeOpenSession() = checkoutDao.observeOpenSession()
    fun observeSession(clientId: String) = checkoutDao.observeSession(clientId)
    fun observeAttempts(clientId: String) = checkoutDao.observeAttempts(clientId)

    fun decodeBreakdown(session: CheckoutSessionEntity): PriceBreakdown =
        PosJson.decodeFromString(PriceBreakdown.serializer(), session.breakdownJson)

    /**
     * The "Done" write: order + lines + payments + receipt sequence + closing the session, in ONE transaction.
     * Idempotent: if this clientId already has an order, that order's id is returned and nothing is written.
     */
    suspend fun completeSession(clientId: String, approvedCards: List<CardAttemptEntity>, cash: NewPayment?, completedAtServer: Long): Long =
        db.withTransaction {
            orderDao.orderByClientId(clientId)?.let { return@withTransaction it.localId }
            val session = checkoutDao.session(clientId) ?: error("No checkout session $clientId")
            check(session.status == SessionStatus.OPEN) { "Session $clientId is ${session.status}" }
            val payments = approvedCards.map { NewPayment(PaymentMethod.CARD, it.amount, cardRef = it.ref, authCode = it.authCode) } + listOfNotNull(cash)
            check(payments.sumOf { it.amount } == session.payable) { "Payments ${payments.sumOf { it.amount }} do not cover payable ${session.payable}" }
            val localId = writePaidOrderInTransaction(
                PaidOrder(
                    clientId = clientId,
                    breakdown = decodeBreakdown(session),
                    businessDay = session.businessDay,
                    createdAtServer = session.createdAtServer,
                    completedAtServer = completedAtServer,
                    timeSource = session.timeSource,
                    payments = payments,
                ),
            )
            check(checkoutDao.closeSession(clientId, SessionStatus.COMPLETED, localId) == 1) { "Session $clientId was closed concurrently" }
            localId
        }

    /** Used by the seeder; same write path as a live sale. */
    suspend fun writePaidOrder(order: PaidOrder): Long = db.withTransaction { writePaidOrderInTransaction(order) }

    private suspend fun writePaidOrderInTransaction(order: PaidOrder): Long {
        val b = order.breakdown
        val seq = (orderDao.sequence(order.businessDay)?.lastSeq ?: 0) + 1
        orderDao.upsertSequence(com.example.first_cafe_pos_saiful.data.db.ReceiptSequenceEntity(order.businessDay, seq))
        val receiptNo = ReceiptNumber.format(AppConfig.TERMINAL_ID, LocalDate.parse(order.businessDay), seq)
        val localId = orderDao.insertOrder(
            OrderEntity(
                clientId = order.clientId,
                receiptNo = receiptNo,
                terminalId = AppConfig.TERMINAL_ID,
                businessDay = order.businessDay,
                createdAtServer = order.createdAtServer,
                completedAtServer = order.completedAtServer,
                timeSource = order.timeSource,
                catalogVersion = b.catalogVersion,
                couponCode = b.couponCode,
                couponStatus = b.couponStatus.name,
                linesTotal = b.linesTotal,
                promotionsJson = PosJson.encodeToString(ListSerializer(AppliedPromotion.serializer()), b.promotions),
                promotionTotal = b.promotionTotal,
                subtotal = b.subtotal,
                discountId = b.discount?.id,
                discountAmount = b.discountAmount,
                vat = b.vat,
                totalExact = b.totalExact,
                payable = b.payable,
                syncStatus = order.syncStatus,
                serverOrderNo = order.serverOrderNo,
                syncedAtServer = if (order.syncStatus == SyncStatus.SYNCED) order.completedAtServer else null,
            ),
        )
        orderDao.insertLines(
            b.lines.map { l ->
                OrderLineEntity(
                    orderLocalId = localId,
                    lineNo = l.lineNo,
                    productId = l.productId,
                    productName = l.productName,
                    category = l.category,
                    sizeId = l.sizeId,
                    sizeName = l.sizeName,
                    modifiersJson = PosJson.encodeToString(ListSerializer(PricedModifier.serializer()), l.modifiers),
                    unitPrice = l.unitPrice,
                    quantity = l.quantity,
                    lineTotal = l.lineTotal,
                    freeUnits = l.freeUnits,
                    promotionDiscount = l.promotionDiscount,
                )
            },
        )
        orderDao.insertPayments(
            order.payments.map { p ->
                PaymentEntity(
                    orderLocalId = localId,
                    method = p.method,
                    amount = p.amount,
                    tendered = p.tendered,
                    change = p.change,
                    cardRef = p.cardRef,
                    authCode = p.authCode,
                )
            },
        )
        return localId
    }
}
