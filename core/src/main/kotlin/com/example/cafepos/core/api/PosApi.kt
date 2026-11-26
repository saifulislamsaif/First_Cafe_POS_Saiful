package com.example.cafepos.core.api

import com.example.cafepos.core.catalog.Catalog
import com.example.cafepos.core.pricing.AppliedPromotion
import kotlinx.serialization.Serializable
import java.io.IOException

/** The backend contract. Every call may throw [IOException] (including [HttpException]). */
interface PosApi {
    suspend fun getCatalog(): CatalogResponse
    suspend fun postOrder(order: OrderDto): PostOrderResponse
}

/** A non-2xx response. Retryable, like any IOException. */
class HttpException(val code: Int, message: String) : IOException("HTTP $code: $message")

@Serializable
data class CatalogResponse(val catalog: Catalog, val serverTime: Long) {
    val version: Int get() = catalog.version
}

/**
 * Wire shape of an order (D6). Prices are the ones frozen at the moment of sale (D5), tagged with [catalogVersion].
 * [clientOrderId] is the idempotency key.
 */
@Serializable
data class OrderDto(
    val clientOrderId: String,
    val receiptNo: String,
    val terminalId: String,
    val businessDay: String,
    val createdAtServer: Long,
    val catalogVersion: Int,
    val couponCode: String? = null,
    val lines: List<OrderLineDto>,
    val totals: OrderTotalsDto,
    val payments: List<PaymentDto>,
)

@Serializable
data class OrderLineDto(
    val lineNo: Int,
    val productId: String,
    val productName: String,
    val category: String,
    val sizeId: String? = null,
    val sizeName: String? = null,
    val modifiers: List<ModifierDto> = emptyList(),
    val unitPrice: Long,
    val quantity: Int,
    val lineTotal: Long,
    val freeUnits: Int = 0,
    val promotionDiscount: Long = 0,
)

@Serializable
data class ModifierDto(val optionId: String, val name: String, val unitPrice: Long, val quantity: Int)

@Serializable
data class OrderTotalsDto(
    val linesTotal: Long,
    val promotions: List<AppliedPromotion>,
    val subtotal: Long,
    val discountId: String? = null,
    val discountAmount: Long = 0,
    val vat: Long,
    val totalExact: Long,
    val payable: Long,
)

@Serializable
data class PaymentDto(
    val method: String,
    val amount: Long,
    val tendered: Long? = null,
    val change: Long? = null,
    val cardRef: String? = null,
    val authCode: String? = null,
)

@Serializable
data class PostOrderResponse(val serverOrderNo: String, val serverTime: Long, val duplicate: Boolean)

/** Pushed by the (fake) WebSocket when the server accepts an order. */
@Serializable
data class ServerOrderEvent(val clientOrderId: String, val serverOrderNo: String, val receiptNo: String, val serverTime: Long)
