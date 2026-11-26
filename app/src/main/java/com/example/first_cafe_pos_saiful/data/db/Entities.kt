package com.example.first_cafe_pos_saiful.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.cafepos.core.time.TimeSource

enum class SessionStatus { OPEN, COMPLETED, CANCELLED }

enum class CardAttemptStatus { PENDING, APPROVED, DECLINED, UNKNOWN, VOIDED }

/** How a card attempt got its final status. */
enum class ResolvedBy { TERMINAL, RECOVERY, CASHIER }

enum class SyncStatus { PENDING_SYNC, SYNCED, FAILED }

enum class PaymentMethod { CASH, CARD }

@Entity(tableName = "catalog_cache")
data class CatalogCacheEntity(
    @PrimaryKey val id: Int = 0,
    val version: Int,
    val json: String,
    val fetchedAtServer: Long,
)

/** A checkout in progress. Created when the cashier taps Checkout; holds the clientId and frozen prices (D3, D5). */
@Entity(tableName = "checkout_sessions", indices = [Index(value = ["clientId"], unique = true), Index("status")])
data class CheckoutSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val clientId: String,
    val status: SessionStatus,
    val createdAtServer: Long,
    val businessDay: String,
    val timeSource: TimeSource,
    val catalogVersion: Int,
    val couponCode: String?,
    val cartJson: String,
    val breakdownJson: String,
    val payable: Long,
    val orderLocalId: Long? = null,
)

/** One call to the terminal. Inserted (PENDING) and committed before charge() is called. */
@Entity(tableName = "card_attempts", indices = [Index(value = ["ref"], unique = true), Index("sessionClientId"), Index("status")])
data class CardAttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val ref: String,
    val sessionClientId: String,
    val amount: Long,
    val status: CardAttemptStatus,
    val authCode: String? = null,
    val declineReason: String? = null,
    val resolvedBy: ResolvedBy? = null,
    val createdAtServer: Long,
    val resolvedAtServer: Long? = null,
)

/** A paid order. localId is autoincrement, so it is also the creation order used for sync. */
@Entity(
    tableName = "orders",
    indices = [Index(value = ["clientId"], unique = true), Index(value = ["receiptNo"], unique = true), Index("businessDay"), Index("syncStatus")],
)
data class OrderEntity(
    @PrimaryKey(autoGenerate = true) val localId: Long = 0,
    val clientId: String,
    val receiptNo: String,
    val terminalId: String,
    val businessDay: String,
    val createdAtServer: Long,
    val completedAtServer: Long,
    val timeSource: TimeSource,
    val catalogVersion: Int,
    val couponCode: String?,
    val couponStatus: String,
    val linesTotal: Long,
    val promotionsJson: String,
    val promotionTotal: Long,
    val subtotal: Long,
    val discountId: String?,
    val discountAmount: Long,
    val vat: Long,
    val totalExact: Long,
    val payable: Long,
    val syncStatus: SyncStatus = SyncStatus.PENDING_SYNC,
    val syncAttempts: Int = 0,
    val lastSyncError: String? = null,
    val serverOrderNo: String? = null,
    val syncedAtServer: Long? = null,
)

@Entity(
    tableName = "order_lines",
    foreignKeys = [ForeignKey(entity = OrderEntity::class, parentColumns = ["localId"], childColumns = ["orderLocalId"])],
    indices = [Index("orderLocalId")],
)
data class OrderLineEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderLocalId: Long,
    val lineNo: Int,
    val productId: String,
    val productName: String,
    val category: String,
    val sizeId: String?,
    val sizeName: String?,
    val modifiersJson: String,
    val unitPrice: Long,
    val quantity: Int,
    val lineTotal: Long,
    val freeUnits: Int,
    val promotionDiscount: Long,
)

@Entity(
    tableName = "payments",
    foreignKeys = [ForeignKey(entity = OrderEntity::class, parentColumns = ["localId"], childColumns = ["orderLocalId"])],
    indices = [Index("orderLocalId"), Index(value = ["cardRef"], unique = true)],
)
data class PaymentEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderLocalId: Long,
    val method: PaymentMethod,
    /** Amount applied to the order. For cash this is the remaining due, not the tendered amount. */
    val amount: Long,
    val tendered: Long? = null,
    val change: Long? = null,
    val cardRef: String? = null,
    val authCode: String? = null,
)

@Entity(tableName = "receipt_sequences")
data class ReceiptSequenceEntity(
    @PrimaryKey val businessDay: String,
    val lastSeq: Int,
)
