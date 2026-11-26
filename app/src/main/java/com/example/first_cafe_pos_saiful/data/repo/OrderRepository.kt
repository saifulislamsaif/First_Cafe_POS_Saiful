package com.example.first_cafe_pos_saiful.data.repo

import com.example.cafepos.core.api.ModifierDto
import com.example.cafepos.core.api.OrderDto
import com.example.cafepos.core.api.OrderLineDto
import com.example.cafepos.core.api.OrderTotalsDto
import com.example.cafepos.core.api.PaymentDto
import com.example.cafepos.core.catalog.PosJson
import com.example.cafepos.core.pricing.AppliedPromotion
import com.example.cafepos.core.pricing.PricedModifier
import com.example.first_cafe_pos_saiful.data.db.OrderDao
import com.example.first_cafe_pos_saiful.data.db.OrderEntity
import com.example.first_cafe_pos_saiful.data.db.OrderLineEntity
import com.example.first_cafe_pos_saiful.data.db.PaymentEntity
import com.example.first_cafe_pos_saiful.sync.SyncScheduler
import kotlinx.serialization.builtins.ListSerializer
import javax.inject.Inject
import javax.inject.Singleton

data class OrderDetail(val order: OrderEntity, val lines: List<OrderLineEntity>, val payments: List<PaymentEntity>)

@Singleton
class OrderRepository @Inject constructor(
    private val orderDao: OrderDao,
    private val scheduler: SyncScheduler,
) {
    fun observeAll() = orderDao.observeAll()
    fun observeDay(day: String) = orderDao.observeDay(day)
    fun observeOrder(localId: Long) = orderDao.observeOrder(localId)
    fun observePayments(localId: Long) = orderDao.observePayments(localId)

    suspend fun detail(localId: Long): OrderDetail? {
        val order = orderDao.order(localId) ?: return null
        return OrderDetail(order, orderDao.lines(localId), orderDao.payments(localId))
    }

    /** FAILED -> PENDING_SYNC with attempts reset, then sync again. Nothing is deleted. */
    suspend fun retry(localId: Long): Boolean {
        val changed = orderDao.retryFailed(localId) == 1
        if (changed) scheduler.enqueue()
        return changed
    }

    suspend fun retryAllFailed(): Int = orderDao.retryAllFailed().also { if (it > 0) scheduler.enqueue() }

    /** Builds the wire DTO purely from stored rows: the frozen prices (D5). */
    suspend fun toDto(order: OrderEntity): OrderDto {
        val lines = orderDao.lines(order.localId)
        val payments = orderDao.payments(order.localId)
        return OrderDto(
            clientOrderId = order.clientId,
            receiptNo = order.receiptNo,
            terminalId = order.terminalId,
            businessDay = order.businessDay,
            createdAtServer = order.createdAtServer,
            catalogVersion = order.catalogVersion,
            couponCode = order.couponCode,
            lines = lines.map { l ->
                OrderLineDto(
                    lineNo = l.lineNo,
                    productId = l.productId,
                    productName = l.productName,
                    category = l.category,
                    sizeId = l.sizeId,
                    sizeName = l.sizeName,
                    modifiers = decodeModifiers(l.modifiersJson).map { ModifierDto(it.optionId, it.name, it.unitPrice, it.quantity) },
                    unitPrice = l.unitPrice,
                    quantity = l.quantity,
                    lineTotal = l.lineTotal,
                    freeUnits = l.freeUnits,
                    promotionDiscount = l.promotionDiscount,
                )
            },
            totals = OrderTotalsDto(
                linesTotal = order.linesTotal,
                promotions = decodePromotions(order.promotionsJson),
                subtotal = order.subtotal,
                discountId = order.discountId,
                discountAmount = order.discountAmount,
                vat = order.vat,
                totalExact = order.totalExact,
                payable = order.payable,
            ),
            payments = payments.map { PaymentDto(it.method.name, it.amount, it.tendered, it.change, it.cardRef, it.authCode) },
        )
    }

    companion object {
        fun decodeModifiers(json: String): List<PricedModifier> = PosJson.decodeFromString(ListSerializer(PricedModifier.serializer()), json)
        fun decodePromotions(json: String): List<AppliedPromotion> = PosJson.decodeFromString(ListSerializer(AppliedPromotion.serializer()), json)
    }
}
