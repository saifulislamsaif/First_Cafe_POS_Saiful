package com.example.first_cafe_pos_saiful.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface CatalogDao {
    @Upsert
    suspend fun upsert(entity: CatalogCacheEntity)

    @Query("SELECT * FROM catalog_cache WHERE id = 0")
    fun observe(): Flow<CatalogCacheEntity?>

    @Query("SELECT * FROM catalog_cache WHERE id = 0")
    suspend fun get(): CatalogCacheEntity?
}

@Dao
interface CheckoutDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertSession(session: CheckoutSessionEntity): Long

    @Query("SELECT * FROM checkout_sessions WHERE clientId = :clientId")
    suspend fun session(clientId: String): CheckoutSessionEntity?

    @Query("SELECT * FROM checkout_sessions WHERE clientId = :clientId")
    fun observeSession(clientId: String): Flow<CheckoutSessionEntity?>

    @Query("SELECT * FROM checkout_sessions WHERE status = 'OPEN' ORDER BY id LIMIT 1")
    fun observeOpenSession(): Flow<CheckoutSessionEntity?>

    @Query("SELECT * FROM checkout_sessions WHERE status = 'OPEN' ORDER BY id LIMIT 1")
    suspend fun openSession(): CheckoutSessionEntity?

    @Query("UPDATE checkout_sessions SET status = :status, orderLocalId = :orderLocalId WHERE clientId = :clientId AND status = 'OPEN'")
    suspend fun closeSession(clientId: String, status: SessionStatus, orderLocalId: Long?): Int

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAttempt(attempt: CardAttemptEntity): Long

    @Query("SELECT * FROM card_attempts WHERE ref = :ref")
    suspend fun attempt(ref: String): CardAttemptEntity?

    @Query("SELECT * FROM card_attempts WHERE id = :id")
    suspend fun attemptById(id: Long): CardAttemptEntity?

    @Query("SELECT * FROM card_attempts WHERE sessionClientId = :clientId ORDER BY id")
    suspend fun attempts(clientId: String): List<CardAttemptEntity>

    @Query("SELECT * FROM card_attempts WHERE sessionClientId = :clientId ORDER BY id")
    fun observeAttempts(clientId: String): Flow<List<CardAttemptEntity>>

    @Query("SELECT * FROM card_attempts WHERE status = 'PENDING' ORDER BY id")
    suspend fun pendingAttempts(): List<CardAttemptEntity>

    /** Only resolves an attempt that is still in [expected]; returns rows changed (0 = someone got there first). */
    @Query(
        """UPDATE card_attempts SET status = :status, authCode = COALESCE(:authCode, authCode), declineReason = :declineReason,
           resolvedBy = :resolvedBy, resolvedAtServer = :resolvedAt WHERE ref = :ref AND status = :expected"""
    )
    suspend fun resolveAttempt(
        ref: String,
        expected: CardAttemptStatus,
        status: CardAttemptStatus,
        authCode: String?,
        declineReason: String?,
        resolvedBy: ResolvedBy,
        resolvedAt: Long,
    ): Int
}

data class SummaryTotals(val totalPayable: Long, val orderCount: Int, val unsyncedCount: Int)
data class MethodTotal(val method: PaymentMethod, val total: Long)
data class TopItemRow(val productId: String, val productName: String, val units: Int)

@Dao
interface OrderDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertOrder(order: OrderEntity): Long

    @Insert
    suspend fun insertLines(lines: List<OrderLineEntity>)

    @Insert
    suspend fun insertPayments(payments: List<PaymentEntity>)

    @Query("SELECT * FROM receipt_sequences WHERE businessDay = :day")
    suspend fun sequence(day: String): ReceiptSequenceEntity?

    @Upsert
    suspend fun upsertSequence(seq: ReceiptSequenceEntity)

    @Query("SELECT * FROM orders WHERE localId = :localId")
    suspend fun order(localId: Long): OrderEntity?

    @Query("SELECT * FROM orders WHERE clientId = :clientId")
    suspend fun orderByClientId(clientId: String): OrderEntity?

    @Query("SELECT * FROM orders WHERE localId = :localId")
    fun observeOrder(localId: Long): Flow<OrderEntity?>

    @Query("SELECT * FROM order_lines WHERE orderLocalId = :localId ORDER BY lineNo")
    suspend fun lines(localId: Long): List<OrderLineEntity>

    @Query("SELECT * FROM payments WHERE orderLocalId = :localId ORDER BY id")
    suspend fun payments(localId: Long): List<PaymentEntity>

    @Query("SELECT * FROM payments WHERE orderLocalId = :localId ORDER BY id")
    fun observePayments(localId: Long): Flow<List<PaymentEntity>>

    @Query("SELECT * FROM orders ORDER BY localId DESC")
    fun observeAll(): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders WHERE businessDay = :day ORDER BY localId")
    fun observeDay(day: String): Flow<List<OrderEntity>>

    @Query("SELECT COUNT(*) FROM orders")
    suspend fun count(): Int

    /** The sync queue, in creation order. */
    @Query("SELECT * FROM orders WHERE syncStatus = 'PENDING_SYNC' ORDER BY localId")
    suspend fun pendingSync(): List<OrderEntity>

    @Query("UPDATE orders SET syncStatus = 'SYNCED', serverOrderNo = :serverOrderNo, syncedAtServer = :serverTime, lastSyncError = NULL WHERE localId = :localId")
    suspend fun markSynced(localId: Long, serverOrderNo: String, serverTime: Long)

    @Query("UPDATE orders SET syncStatus = :status, syncAttempts = :attempts, lastSyncError = :error WHERE localId = :localId")
    suspend fun markSyncFailure(localId: Long, status: SyncStatus, attempts: Int, error: String?)

    @Query("UPDATE orders SET syncStatus = 'PENDING_SYNC', syncAttempts = 0, lastSyncError = NULL WHERE localId = :localId AND syncStatus = 'FAILED'")
    suspend fun retryFailed(localId: Long): Int

    @Query("UPDATE orders SET syncStatus = 'PENDING_SYNC', syncAttempts = 0, lastSyncError = NULL WHERE syncStatus = 'FAILED'")
    suspend fun retryAllFailed(): Int

    // ---- Sales summary (Part E), all live Flows ----
    @Query(
        """SELECT COALESCE(SUM(payable), 0) AS totalPayable, COUNT(*) AS orderCount,
           COALESCE(SUM(CASE WHEN syncStatus != 'SYNCED' THEN 1 ELSE 0 END), 0) AS unsyncedCount
           FROM orders WHERE businessDay = :day"""
    )
    fun observeTotals(day: String): Flow<SummaryTotals>

    @Query(
        """SELECT p.method AS method, COALESCE(SUM(p.amount), 0) AS total FROM payments p
           JOIN orders o ON o.localId = p.orderLocalId WHERE o.businessDay = :day GROUP BY p.method"""
    )
    fun observeMethodTotals(day: String): Flow<List<MethodTotal>>

    /** Units = line quantity, so free bakery units count as sold. */
    @Query(
        """SELECT l.productId AS productId, l.productName AS productName, SUM(l.quantity) AS units FROM order_lines l
           JOIN orders o ON o.localId = l.orderLocalId WHERE o.businessDay = :day
           GROUP BY l.productId ORDER BY units DESC, l.productName ASC LIMIT 1"""
    )
    fun observeTopItem(day: String): Flow<TopItemRow?>
}
